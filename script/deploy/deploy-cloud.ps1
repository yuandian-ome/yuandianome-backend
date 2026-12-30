# 一键部署后台服务到生产云服务器（Windows 开发机）
# 用法：
#   powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1
#   powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1 -Version 20261231-1000-abc1234
#   powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1 -SqlFiles sql/mysql/ome-refactor-v12.sql
#   powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1 -SkipBuild   # 复用已构建的 jar
#
# 流程：
#   1. 关闭云端调试模式：在 /opt/yuandianome/backend.env 中显式写入
#        OME_DEBUG_ADMIN_LOGIN_ENABLED=false
#        OME_DEBUG_MOCK_DEVICE_ONLINE_ENABLED=false
#      （修改前自动备份 backend.env）
#   2. 本地构建打包（调用 build-release.ps1），生成带版本号的 yudao-server-<version>.jar
#   3. 推送 jar 到服务器 /tmp/，并同步 deploy-release.sh / db-migrate.sh / health-check.sh 到 OME_DEPLOY_APP_DIR
#   4. 调用服务器 deploy-release.sh 安装新版本并重启云服务（失败自动回滚），随后校验调试模式已关闭并执行线上健康检查
#
# 远端服务器配置（统一由 script/deploy/.env 管理）：
#   复制 script/deploy/.env.sample 为 script/deploy/.env 并填写服务器信息（.env 已被 .gitignore 忽略，不会提交到代码库）。
#   配置项：OME_DEPLOY_HOST / OME_DEPLOY_USER / OME_DEPLOY_SSH_PORT / OME_DEPLOY_PASSWORD / OME_DEPLOY_APP_DIR 等；
#   命令行参数 -Server / -User / -RemoteAppDir / -UseSsh 优先级高于 .env。
#
# 远程连接方式：
#   - 默认优先使用 OME_DEPLOY_REMOTE_TOOL 或 D:\YuanDianOme\tools\deploy\remote.js（存在且 node 可用时，非交互上传/执行），
#     remote.js 同样读取同一份 .env（通过 OME_DEPLOY_ENV_FILE 传入）
#   - 否则回退到系统 ssh / scp（需已配置免密登录，或在终端中按提示输入密码）
#
# 注意：本脚本不保存任何生产密码或密钥；密码仅存放在本地 .env（已忽略，不提交）或终端环境变量 OME_DEPLOY_PASSWORD。

[CmdletBinding()]
param(
    [string]$Version,
    [string]$EnvFile = '',
    [string]$Server = '',
    [string]$User = '',
    [string]$RemoteAppDir = '',
    [string]$RemoteTool = '',
    [string[]]$SqlFiles = @(),
    [switch]$SkipBuild,
    [switch]$SkipStopLocal,
    [switch]$UseSsh
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$buildScript = Join-Path $PSScriptRoot 'build-release.ps1'
$targetDir = Join-Path $repoRoot 'yudao-server\target'

function Read-DeployEnvFile {
    param([Parameter(Mandatory = $true)][string]$Path)
    $map = @{}
    foreach ($raw in [System.IO.File]::ReadAllLines($Path, [System.Text.Encoding]::UTF8)) {
        $line = $raw.Trim()
        if (-not $line -or $line.StartsWith('#')) { continue }
        if ($line -match '^(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$') {
            $key = $Matches[1]
            $val = $Matches[2].Trim()
            if ($val.Length -ge 2 -and (($val.StartsWith('"') -and $val.EndsWith('"')) -or ($val.StartsWith("'") -and $val.EndsWith("'")))) {
                $val = $val.Substring(1, $val.Length - 2)
            }
            $map[$key] = $val
        }
    }
    return $map
}

# ---------------- 读取 .env 部署配置 ----------------
$envPath = ''
if ($EnvFile) {
    if (-not (Test-Path $EnvFile)) {
        throw "指定的部署配置文件不存在：$EnvFile"
    }
    $envPath = (Resolve-Path $EnvFile).Path
} else {
    $candidates = @(
        (Join-Path $PSScriptRoot '.env'),
        (Join-Path $repoRoot '.env')
    )
    foreach ($c in $candidates) {
        if (Test-Path $c) {
            $envPath = (Resolve-Path $c).Path
            break
        }
    }
}
if (-not $envPath) {
    throw "未找到部署配置文件（$($candidates[0])）。请先复制模板并填写服务器信息：Copy-Item `"$PSScriptRoot\.env.sample`" `"$PSScriptRoot\.env`""
}
$deployEnv = Read-DeployEnvFile -Path $envPath
Write-Host "已读取部署配置：$envPath"

function Get-DeployConfig {
    param([string]$Key, [string]$Default = '')
    if ($deployEnv.ContainsKey($Key) -and $deployEnv[$Key] -ne '') { return $deployEnv[$Key] }
    return $Default
}

if (-not $Server) { $Server = Get-DeployConfig 'OME_DEPLOY_HOST' }
if (-not $User) { $User = Get-DeployConfig 'OME_DEPLOY_USER' 'root' }
$sshPort = Get-DeployConfig 'OME_DEPLOY_SSH_PORT' '22'
if (-not $RemoteAppDir) { $RemoteAppDir = Get-DeployConfig 'OME_DEPLOY_APP_DIR' '/opt/yuandianome' }
if (-not $RemoteTool) { $RemoteTool = Get-DeployConfig 'OME_DEPLOY_REMOTE_TOOL' }
if (-not $PSBoundParameters.ContainsKey('UseSsh') -and ((Get-DeployConfig 'OME_DEPLOY_USE_SSH' 'false') -match '^(1|true|yes|on)$')) {
    $UseSsh = $true
}
if (-not $Server) {
    throw "部署配置文件 $envPath 中未配置 OME_DEPLOY_HOST（目标云服务器地址），请参考 .env.sample 填写"
}
if (-not ($sshPort -match '^\d+$')) {
    throw "OME_DEPLOY_SSH_PORT 配置不合法：$sshPort"
}
$remoteAppDir = $RemoteAppDir.TrimEnd('/')
$remoteTmpJar = ''

# ---------------- 远端连接封装 ----------------
$script:useRemoteJs = $false
$script:nodeExe = ''
$script:remoteToolPath = ''

if (-not $UseSsh) {
    $candidate = if ($RemoteTool) { $RemoteTool } else { 'D:\YuanDianOme\tools\deploy\remote.js' }
    if (Test-Path $candidate) {
        $nodeCmd = Get-Command node -ErrorAction SilentlyContinue
        if (-not $nodeCmd -and (Test-Path 'C:\Program Files\nodejs\node.exe')) {
            $nodeCmd = Get-Item 'C:\Program Files\nodejs\node.exe'
        }
        if ($nodeCmd) {
            $script:useRemoteJs = $true
            $script:nodeExe = if ($nodeCmd.Source) { $nodeCmd.Source } else { $nodeCmd.FullName }
            $script:remoteToolPath = (Resolve-Path $candidate).Path
            # 让 remote.js 读取同一份 .env（含 OME_DEPLOY_PASSWORD 等），命令行覆盖项通过环境变量传入
            $env:OME_DEPLOY_ENV_FILE = $envPath
            $env:REMOTE_HOST = $Server
            $env:REMOTE_USER = $User
            $env:REMOTE_PORT = $sshPort
            $pass = if ($env:OME_DEPLOY_PASSWORD) { $env:OME_DEPLOY_PASSWORD } else { Get-DeployConfig 'OME_DEPLOY_PASSWORD' }
            if ($pass) {
                $env:REMOTE_PASS = $pass
            }
        }
    }
}
if (-not $script:useRemoteJs) {
    foreach ($cmd in 'ssh', 'scp') {
        if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) {
            throw "未找到 $cmd 命令，且未找到可用的 remote.js（$RemoteTool），无法连接服务器"
        }
    }
}
$sshTarget = "${User}@${Server}"
Write-Host "部署目标：$sshTarget（端口 $sshPort，部署目录 $RemoteAppDir）"

function Invoke-RemoteCommand {
    param([Parameter(Mandatory = $true)][string]$Command)
    # PowerShell 多行字符串为 CRLF，远端 bash 需要 LF；通过临时脚本 + bash -s 执行，避免参数引号被 Windows 命令行改写
    $remoteCmd = ($Command -replace "`r`n", "`n" -replace "`r", "`n")
    $tmpFile = [System.IO.Path]::GetTempFileName()
    try {
        [System.IO.File]::WriteAllText($tmpFile, $remoteCmd + "`n", (New-Object System.Text.UTF8Encoding($false)))
        if ($script:useRemoteJs) {
            & $script:nodeExe $script:remoteToolPath 'script' $tmpFile
        } else {
            $content = [System.IO.File]::ReadAllText($tmpFile, [System.Text.Encoding]::UTF8)
            $content | & ssh -p $sshPort $sshTarget 'bash -s'
        }
        if ($LASTEXITCODE -ne 0) {
            throw "远端命令执行失败（退出码 $LASTEXITCODE）"
        }
    } finally {
        Remove-Item -Path $tmpFile -Force -ErrorAction SilentlyContinue
    }
}

function Send-RemoteFile {
    param(
        [Parameter(Mandatory = $true)][string]$LocalPath,
        [Parameter(Mandatory = $true)][string]$RemotePath
    )
    if (-not (Test-Path $LocalPath)) {
        throw "本地文件不存在：$LocalPath"
    }
    if ($script:useRemoteJs) {
        & $script:nodeExe $script:remoteToolPath 'upload' $LocalPath $RemotePath
    } else {
        & scp -P $sshPort $LocalPath "${sshTarget}:${RemotePath}"
    }
    if ($LASTEXITCODE -ne 0) {
        throw "上传文件失败（退出码 $LASTEXITCODE）：$LocalPath -> $RemotePath"
    }
}

# ---------------- 1. 关闭云端调试模式 ----------------
$disableDebugCmd = @'
set -e
ENV_FILE=/opt/yuandianome/backend.env
mkdir -p /opt/yuandianome/backup
if [ -f "$ENV_FILE" ]; then
  cp -a "$ENV_FILE" "/opt/yuandianome/backup/backend.env.$(date +%Y%m%d%H%M%S).bak"
fi
set_env() {
  key="$1"
  val="$2"
  tmp=$(mktemp /tmp/backend.env.XXXXXX)
  if [ -f "$ENV_FILE" ]; then
    grep -vE "^[[:space:]]*(export[[:space:]]+)?${key}=" "$ENV_FILE" > "$tmp" || true
  else
    : > "$tmp"
  fi
  printf '%s=%s\n' "$key" "$val" >> "$tmp"
  cat "$tmp" > "$ENV_FILE"
  rm -f "$tmp"
}
set_env OME_DEBUG_ADMIN_LOGIN_ENABLED false
set_env OME_DEBUG_MOCK_DEVICE_ONLINE_ENABLED false
chmod 600 "$ENV_FILE"
grep -E '^OME_DEBUG_(ADMIN_LOGIN|MOCK_DEVICE_ONLINE)_ENABLED=' "$ENV_FILE"
'@
$disableDebugCmd = $disableDebugCmd.Replace('/opt/yuandianome', $remoteAppDir)

Write-Host '[1/4] 关闭云端调试模式（OME_DEBUG_ADMIN_LOGIN_ENABLED / OME_DEBUG_MOCK_DEVICE_ONLINE_ENABLED = false）...'
Invoke-RemoteCommand $disableDebugCmd

# ---------------- 2. 构建打包 ----------------
if (-not $SkipBuild) {
    $shortSha = 'unknown'
    $branch = 'unknown'
    $dirty = $false
    try {
        $sha = & git -C $repoRoot rev-parse --short HEAD 2>$null
        if ($LASTEXITCODE -eq 0 -and $sha) { $shortSha = ("$sha").Trim() }
        $br = & git -C $repoRoot rev-parse --abbrev-ref HEAD 2>$null
        if ($LASTEXITCODE -eq 0 -and $br) { $branch = ("$br").Trim() }
        $status = & git -C $repoRoot status --porcelain 2>$null
        if ($status) { $dirty = $true }
    } catch {
        # 非 git 环境使用 unknown
    }
    if (-not $Version) {
        $Version = '{0}-{1}' -f (Get-Date -Format 'yyyyMMdd-HHmm'), $shortSha
        if ($dirty) { $Version = "$Version-dirty" }
    }
    # Windows 下本机运行中的后端会占用 target/yudao-server.jar，导致 mvn clean 失败，构建前先停止本机后端
    $localBackendScript = Join-Path $repoRoot 'script\local\backend.ps1'
    if ((-not $SkipStopLocal) -and (Test-Path $localBackendScript)) {
        Write-Host '[2/4] 停止本机后端（释放 target/yudao-server.jar）...'
        & powershell -NoProfile -ExecutionPolicy Bypass -File $localBackendScript stop
    }
    Write-Host "[2/4] 构建打包（version=$Version commit=$shortSha branch=$branch）..."
    & powershell -NoProfile -ExecutionPolicy Bypass -File $buildScript -Version $Version
    if ($LASTEXITCODE -ne 0) {
        throw "构建失败，退出码 $LASTEXITCODE"
    }
} else {
    if (-not $Version) {
        $latest = Get-ChildItem -Path $targetDir -Filter 'yudao-server-*.jar' -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if (-not $latest) {
            throw '未找到已构建的发布包，请去掉 -SkipBuild 重新构建'
        }
        $Version = $latest.Name -replace '^yudao-server-', '' -replace '\.jar$', ''
    }
    Write-Host "[2/4] 跳过构建，使用已有版本：$Version"
}

$versionedJar = Join-Path $targetDir "yudao-server-$Version.jar"
if (-not (Test-Path $versionedJar)) {
    throw "未找到发布包：$versionedJar"
}

# 从 jar 内 META-INF/build-info.properties 读取 commit / buildTime（失败则回退 git 短 commit）
$commit = 'unknown'
$buildTime = 'unknown'
try {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($versionedJar)
    try {
        $entry = $zip.Entries | Where-Object { $_.FullName -eq 'META-INF/build-info.properties' } | Select-Object -First 1
        if ($entry) {
            $reader = New-Object System.IO.StreamReader($entry.Open())
            try {
                $infoText = $reader.ReadToEnd()
            } finally {
                $reader.Close()
            }
            $lines = $infoText -split "`r?`n"
            $commitLine = $lines | Where-Object { $_ -match '^build\.commit=' } | Select-Object -First 1
            if ($commitLine) { $commit = ($commitLine -replace '^build\.commit=', '').Trim() }
            $timeLine = $lines | Where-Object { $_ -match '^build\.time=' } | Select-Object -First 1
            if ($timeLine) { $buildTime = ($timeLine -replace '^build\.time=', '').Trim() }
        }
    } finally {
        $zip.Dispose()
    }
} catch {
    # 读取失败不影响发布
}
if (-not $commit -or $commit -eq 'unknown') {
    try {
        $gitCommit = & git -C $repoRoot rev-parse --short HEAD 2>$null
        if ($LASTEXITCODE -eq 0 -and $gitCommit) { $commit = ("$gitCommit").Trim() }
    } catch {
        # 非 git 环境沿用 unknown
    }
}

# ---------------- 3. 推送 jar 与辅助脚本 ----------------
Write-Host "[3/4] 推送发布包到服务器：$versionedJar -> /tmp/"
$remoteTmpJar = "/tmp/yudao-server-$Version.jar"
Send-RemoteFile -LocalPath $versionedJar -RemotePath $remoteTmpJar

$helperScripts = @('deploy-release.sh', 'db-migrate.sh', 'health-check.sh')
$helperRemotePaths = @()
foreach ($helper in $helperScripts) {
    $localHelper = Join-Path $PSScriptRoot $helper
    $remoteHelper = "$remoteAppDir/$helper"
    Send-RemoteFile -LocalPath $localHelper -RemotePath $remoteHelper
    $helperRemotePaths += $remoteHelper
}
$helperList = $helperRemotePaths -join ' '
Invoke-RemoteCommand "sed -i 's/\r`$//' $helperList && chmod +x $helperList"

$sqlRemotePaths = @()
foreach ($sql in $SqlFiles) {
    $resolved = if ([System.IO.Path]::IsPathRooted($sql)) { $sql } else { Join-Path $repoRoot $sql }
    if (-not (Test-Path $resolved)) {
        throw "SQL 文件不存在：$resolved"
    }
    $sqlName = Split-Path -Leaf $resolved
    $remoteSql = "/tmp/$sqlName"
    Send-RemoteFile -LocalPath $resolved -RemotePath $remoteSql
    $sqlRemotePaths += $remoteSql
}

# ---------------- 4. 安装并启动云服务 ----------------
try {
    if ($sqlRemotePaths.Count -gt 0) {
        Write-Host "[4/4] 执行数据库增量迁移：$($sqlRemotePaths -join ', ')"
        Invoke-RemoteCommand "$remoteAppDir/db-migrate.sh --apply $($sqlRemotePaths -join ' ')"
    }

    Write-Host "[4/4] 启动云服务并校验版本：version=$Version commit=$commit buildTime=$buildTime"
    $releaseCmd = "$remoteAppDir/deploy-release.sh --jar $remoteTmpJar --version $Version --commit $commit"
    if ($buildTime -and $buildTime -ne 'unknown') {
        $releaseCmd += " --build-time $buildTime"
    }
    Invoke-RemoteCommand $releaseCmd

    $verifyCmd = @"
set -e
resp=`$(curl -s -m 8 -X POST -H 'tenant-id: 1' -H 'Content-Type: application/json' -d '{"loginCode":"devtools-admin"}' http://127.0.0.1:48080/app-api/member/auth/weixin-mini-app-login || true)
echo "debug-login-probe: `$resp"
if echo "`$resp" | grep -q '"code":0'; then
  echo "debug mode is still enabled: devtools-admin can still login" >&2
  exit 1
fi
$remoteAppDir/health-check.sh --version $Version
"@
    Invoke-RemoteCommand $verifyCmd
    Write-Host "部署完成：版本 $Version 已上线，调试模式已关闭，健康检查通过。"
} finally {
    if ($remoteTmpJar) {
        try {
            Invoke-RemoteCommand "rm -f $remoteTmpJar" | Out-Null
        } catch {
            Write-Warning "清理临时发布包失败：$remoteTmpJar"
        }
    }
}
