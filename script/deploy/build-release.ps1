# 生产发布包构建脚本（Windows 开发机）
# 用法：powershell -ExecutionPolicy Bypass -File script/deploy/build-release.ps1
# 产物：yudao-server/target/yudao-server.jar 以及带版本号的拷贝 yudao-server/target/yudao-server-<version>.jar
# 版本格式：yyyyMMdd-HHmm-<git短commit>（工作区有未提交改动时追加 -dirty）

[CmdletBinding()]
param(
    [string]$Version
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$serverDir = Join-Path $repoRoot 'yudao-server'
$targetDir = Join-Path $serverDir 'target'
$jarFile = Join-Path $targetDir 'yudao-server.jar'

$javaHome = if ($env:OME_JAVA_HOME) { $env:OME_JAVA_HOME } else { 'D:\YuanDianOme\tools\jdk-21' }
$mavenHome = if ($env:OME_MAVEN_HOME) { $env:OME_MAVEN_HOME } else { 'D:\YuanDianOme\tools\maven' }
$mvnCmd = Join-Path $mavenHome 'bin\mvn.cmd'

if (-not (Test-Path $mvnCmd)) {
    throw "未找到 Maven：$mvnCmd，可通过环境变量 OME_MAVEN_HOME 指定"
}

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

$oldJavaHome = $env:JAVA_HOME
$oldPath = $env:Path
try {
    $env:JAVA_HOME = $javaHome
    $env:Path = "$javaHome\bin;$mavenHome\bin;$oldPath"
    Write-Host "开始构建发布包：version=$Version commit=$shortSha branch=$branch ..."
    Push-Location $repoRoot
    try {
        & $mvnCmd '-pl' 'yudao-server' '-am' '-Dmaven.test.skip=true' `
            "-Dbuild.version=$Version" `
            "-Dbuild.commit=$shortSha" `
            "-Dbuild.branch=$branch" `
            'clean' 'package' '-q'
        if ($LASTEXITCODE -ne 0) {
            throw "编译失败，mvn 退出码 $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
} finally {
    $env:JAVA_HOME = $oldJavaHome
    $env:Path = $oldPath
}

if (-not (Test-Path $jarFile)) {
    throw "未找到构建产物：$jarFile"
}
$versionedJar = Join-Path $targetDir "yudao-server-$Version.jar"
Copy-Item -Path $jarFile -Destination $versionedJar -Force

$sizeMb = [math]::Round((Get-Item $jarFile).Length / 1MB, 1)
Write-Host ''
Write-Host '构建完成：'
Write-Host "  版本号  : $Version"
Write-Host "  commit  : $shortSha ($branch)"
Write-Host "  jar     : $jarFile ($sizeMb MB)"
Write-Host "  发布包  : $versionedJar"
Write-Host ''
Write-Host '一键部署（关闭调试模式 + 推送 + 发布 + 校验）：'
Write-Host '  powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1'
Write-Host '手工上传并部署示例：'
Write-Host "  scp `"$versionedJar`" root@47.239.226.120:/tmp/"
Write-Host "  ssh root@47.239.226.120 `/opt/yuandianome/deploy-release.sh --jar /tmp/yudao-server-$Version.jar --version $Version --commit $shortSha"
