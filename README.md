# 元点 Ome 服务端

元点 Ome / 小鲜管家后台服务。底座是 **芋道 yudao-boot-mini**（Spring Boot 3.5 + JDK 17/21），业务按《智能冰箱摄像头云服务端架构方案 v1.1》做成**模块化单体**。

## 架构对齐

云端按五层能力落地，四条通道分离：

| 通道 | 协议 | 当前框架落点 |
| --- | --- | --- |
| 控制面 | MQTT/TLS | 主题常量 + `OmeMqttGateway` 预留；MVP 用 `/app-api/ome/device/events` 接入归一化事件 |
| 数据面 | HTTPS 预签名直传 OSS | `POST /app-api/ome/media/upload-intent`，媒体不走业务处理链路 |
| 语音面 | WebSocket 流式 | 路径预留 `/ome/voice/ws`；文本入口为 `POST /app-api/ome/voice/text` |
| 应用面 | HTTPS REST | 家庭、影子、会话、信念库存、澄清、决策、清单、守护、订阅 |

核心领域对象：`FridgeSession`、`Observation`、`InventoryBelief`、`Clarification`、`MediaAsset`、`VoiceInteraction`、`DomainEvent`。

库存不是绝对账本，而是带置信度的信念状态：高置信度静默入库，中置信度开口确认，低置信度开放追问。接口会明确返回未覆盖区域，不承诺全箱盘点。冷冻区不采集。

事件总线 MVP 使用 Redis Stream + `ome_domain_event` 幂等表，后续可替换 Kafka / RocketMQ。

## 工程结构

```
yuandianome-backend
├── yudao-dependencies        Maven 依赖版本
├── yudao-framework           Web / Security / MyBatis / Redis / 租户等 starter
├── yudao-module-system       管理后台用户、角色、菜单、租户、字典
├── yudao-module-infra        文件、任务、代码生成、API 日志
├── yudao-module-member       C 端会员：手机号登录、微信小程序登录、地址
├── yudao-module-ome          小鲜管家业务模块化单体
├── yudao-server              启动入口
└── sql/mysql                 初始化脚本
```

`yudao-module-ome` 内部按架构分包：

- 用户 / 家庭、设备管理与影子
- 感知入口：会话、媒体上传意图
- 识别管道、状态估计、澄清与反馈
- 决策 / 菜谱、语音对话、执行与交易
- 安全守护、亲情守护、报表、订阅权益、领域事件

接口前缀：

- 管理后台：`/admin-api/**`
- 小程序 / App / 设备：`/app-api/**`

## 本地启动

环境要求：

- JDK 17 或 21
- Maven 3.8+
- MySQL 8
- Redis 6+

1. 创建空数据库 `ruoyi-vue-pro`。已有库不会自动清空演示数据，需要重建后再依次执行：

```text
sql/mysql/ruoyi-vue-pro.sql
sql/mysql/quartz.sql
sql/mysql/member.sql
sql/mysql/ome.sql
sql/mysql/ome-admin.sql
```

初始化脚本只包含表结构、菜单和运行必需配置，不含本地测试数据。

前后端联调需要后端提供打桩数据。打桩 SQL 只放在 `sql/local/`，该目录除 `.gitkeep` 外不会进入代码库。导入：

```text
sql/local/ome-local-test.sql
```

或执行 `powershell -File script/local/load-local-test.ps1`。

本地打桩约定：主键使用 `900000` 及以上号段，业务编号使用 `LOCAL-` 前缀，会员手机号使用 `19900001xxx`，写入标记为 `local-test`。脚本可重复执行。主联调账号 `19900001001 / admin123`，主家庭 `900201`，主设备 `900401`。运营台继续使用 `admin / admin123`。账号、编号和接口对照见本机文件 `sql/local/README.md`。

2. 按本机情况修改 `yudao-server/src/main/resources/application-local.yaml` 中的 MySQL、Redis 账号。默认：

- MySQL：`root / 123456`，库名 `ruoyi-vue-pro`
- Redis：`127.0.0.1:6379`，无密码

上线前还需要配置真实环境变量：

- `OME_DEVICE_INGEST_SECRET`：设备共享接入密钥（旧样机/未配置独立密钥设备的回退密钥）
- `OME_DEVICE_ALLOW_SHARED_SECRET_FALLBACK`：未配置每设备独立密钥时是否允许回退共享密钥，默认 `true`；所有设备切换为独立密钥后建议设为 `false`
- `OME_REPLAY_BASE_URL`：回看视频服务基础地址，默认 `http://127.0.0.1:3000`
- `OME_REPLAY_SERVICE_SECRET`：后端访问回看视频服务的共享密钥（请求头 `X-Ome-Replay-Secret`），需与回看服务 `REPLAY_SERVICE_SECRET`、硬件 `upload_http` 的 `service_secret`/环境变量同值
- `OME_MEDIA_PLAY_TOKEN_SECRET`：媒体短时播放令牌的 HMAC 密钥；留空时回退 `OME_REPLAY_SERVICE_SECRET`/`OME_DEVICE_INGEST_SECRET`，生产建议单独配置
- `WX_MINIAPP_APPID` / `WX_MINIAPP_SECRET`：微信小程序
- `WX_MP_APP_ID` / `WX_MP_SECRET`：微信公众号
- 管理后台「文件配置」中的对象存储，媒体上传依赖预签名地址
- 短信渠道和模板：初始化库不再预置调试通道，短信登录需先配置真实短信
- 识别服务接入前，关门后的会话会标记为失败，不会写入占位观测

3. 编译并启动：

```bash
mvn clean install "-Dmaven.test.skip=true"
```

运行 `cn.iocoder.yudao.server.YudaoServerApplication`。启动成功后访问：

- 健康检查：http://127.0.0.1:48080/app-api/ome/health
- 接口文档：http://127.0.0.1:48080/swagger-ui
- 运营后台：http://127.0.0.1:48080/ome-admin/index.html
- 管理后台默认账号：`admin / admin123`（上线前必须修改）

请求头需要带租户：`tenant-id: 1`。登录后还需带 `Authorization: Bearer <token>`。

设备接入认证：

- 设备接口统一携带 `X-Ome-Device-Secret`，后端按 `deviceSn` / `deviceId` 定位设备后校验：
  - 已配置 `ome_device.device_secret_hash` 的设备只接受该设备的独立密钥，共享密钥不再接受；
  - 未配置独立密钥的旧样机 / 模拟设备，在 `OME_DEVICE_ALLOW_SHARED_SECRET_FALLBACK=true` 时回退校验 `OME_DEVICE_INGEST_SECRET`；
  - 独立密钥在数据库中只保存 SHA-256 哈希，接口返回与日志均不展示哈希。
- 签发 / 重置独立密钥（明文仅本次返回）：小程序登录用户调用 `POST /app-api/ome/device/secret/reset?deviceId=<id>`；运营后台调用 `POST /admin-api/ome/admin/devices/<id>/secret/reset`（需要设备修改权限）。重置后旧密钥立即失效，设备重新绑定也会清除旧密钥。
- 存量库需执行迁移脚本 `sql/mysql/ome-refactor-v11.sql`。

## 生产部署与版本管理

> **代理/模型部署规则：后台服务部署默认按正式环境（生产）执行，直接部署到本页所述云服务器 `47.239.226.120`，不要反问测试还是正式环境，也不要用本地构建/本地启动替代线上部署。完整规则见仓库根目录 `AGENTS.md`（以及 `CLAUDE.md`、`.github/copilot-instructions.md`）。**

### 环境信息

- 生产服务器：`47.239.226.120`（阿里云，`root` 登录，密码由运维线下保管，不写入代码库）
- 域名：`https://yuandianome.top`
- 部署目录：`/opt/yuandianome`
- 数据库：MySQL `127.0.0.1:3306`，库名 `ruoyi-vue-pro`
- 后端进程：systemd 服务 `yuandianome-backend`（`/etc/systemd/system/yuandianome-backend.service`），监听 `127.0.0.1:48080`
- 环境变量：`/opt/yuandianome/backend.env`（`chmod 600`，含数据库、Redis、微信小程序 AppSecret、`DASHSCOPE_API_KEY` 等）
- 日志：`/opt/yuandianome/logs/yudao-server.log`、`backend.out.log`、`backend.err.log`
- 关联服务：`nginx`（`/etc/nginx/sites-enabled/yuandianome`）、`mysql`、`redis-server`、`yuandianome-replay`（回看视频服务，`127.0.0.1:3000`，经 Nginx `/video/` 代理）

> 服务器内存仅约 1.7GB，`/tmp` 是 868MB 的 tmpfs。不要把大文件长期放在 `/tmp`，并保持 `vm.swappiness=60`（已写入 `/etc/sysctl.d/99-zz-yuandianome-swap.conf`）与 2GB swap，避免 Java 后端被 OOM Killer 杀掉。JVM 参数固定在 systemd 中：`-Xms192m -Xmx512m -XX:MetaspaceSize=128m -XX:MaxMetaspaceSize=256m`。

### Jar 版本管理

每次构建会把版本信息写入 `META-INF/build-info.properties`，并可通过健康检查接口读取当前线上运行的版本：

- Maven 属性：`build.version`、`build.commit`、`build.branch`，构建时间取 `maven.build.timestamp`（UTC ISO-8601）
- 版本号格式：`yyyyMMdd-HHmm-<git短commit>`（工作区有未提交改动时追加 `-dirty`）
- `GET /app-api/ome/health`（需要 Header `tenant-id: 1`）返回示例：
  ```json
  {"code":0,"msg":"","data":{"status":"ok","service":"yuandianome-backend","version":"20261229-1620-431e08a","commit":"431e08a","branch":"main","buildTime":"2026-12-29T08:20:00Z"}}
  ```

服务器目录约定：

```text
/opt/yuandianome/
├── releases/
│   ├── yudao-server-20261229-1620-431e08a.jar   # 各版本发布包（保留最近 5 个）
│   └── yudao-server-20261229-1620-431e08a.info  # 版本、commit、构建时间、部署时间、sha256
├── yudao-server.jar -> releases/yudao-server-<version>.jar  # 当前生效版本（符号链接，systemd 指向它）
├── VERSION                                      # 当前生效版本信息
├── backup/                                      # 数据库与旧版本备份
├── deploy-release.sh                            # 发布/回滚/查看脚本
├── db-migrate.sh                                # 数据库备份/增量迁移/恢复脚本
└── health-check.sh                              # 线上健康检查脚本
```

发布脚本 `script/deploy/deploy-release.sh`（服务器上路径 `/opt/yuandianome/deploy-release.sh`）支持的用法：

```bash
# 安装新版本：原子切换符号链接、重启服务、轮询健康检查并校验 version，失败自动回滚
/opt/yuandianome/deploy-release.sh --jar /tmp/yudao-server-<version>.jar --version <version> --commit <commit> [--build-time <time>] [--keep 5]

# 查看已发布版本（* 为当前生效版本）
/opt/yuandianome/deploy-release.sh --list

# 回滚到指定历史版本
/opt/yuandianome/deploy-release.sh --rollback <version>
```

数据库脚本 `script/deploy/db-migrate.sh`（服务器上路径 `/opt/yuandianome/db-migrate.sh`）支持的用法：

```bash
# 仅备份整个数据库到 /opt/yuandianome/backup/ruoyi-vue-pro-<TS>[-标签].sql.gz
/opt/yuandianome/db-migrate.sh --backup [--label <标签>]

# 增量迁移：先自动备份，再按顺序执行尚未执行过的 SQL（已执行记录在 ome_sql_migration 表，按文件名+sha256 去重）；
# 任一 SQL 失败会自动恢复本次备份并退出非零；--no-auto-restore 可关闭自动恢复
/opt/yuandianome/db-migrate.sh --apply /tmp/ome-refactor-v11.sql [更多 SQL ...]

# 只读检查 SQL 是否已执行（不修改数据）
/opt/yuandianome/db-migrate.sh --check /tmp/ome-refactor-v11.sql

# 查看已执行迁移记录与最近数据库备份
/opt/yuandianome/db-migrate.sh --list

# 恢复备份（必须在确认后追加 --confirm；恢复前建议先手动 --backup 一次）
/opt/yuandianome/db-migrate.sh --restore /opt/yuandianome/backup/ruoyi-vue-pro-<TS>.sql.gz --confirm
```

数据库连接信息由脚本从 `/opt/yuandianome/backend.env` 读取（优先 `SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_*`，其次 `MYSQL_*`），可用环境变量 `OME_DB_HOST` / `OME_DB_PORT` / `OME_DB_NAME` / `OME_DB_USER` / `OME_DB_PASSWORD` 覆盖。**禁止在 SQL 已执行后修改其内容**：同名文件内容变化会被脚本拒绝，需改用新文件名（如升级版本号后缀）。

线上健康检查脚本 `script/deploy/health-check.sh`（服务器上路径 `/opt/yuandianome/health-check.sh`）支持的用法：

```bash
# 完整健康检查：systemd 服务 + 本机/公网 health + 运营后台页面 + 版本校验（默认读取 /opt/yuandianome/VERSION）
/opt/yuandianome/health-check.sh

# 发布后校验本次发布的版本号（期望版本与线上 health 返回的 version 一致），可同时输出 JSON
/opt/yuandianome/health-check.sh --version 20261229-1620-431e08a
/opt/yuandianome/health-check.sh --version 20261229-1620-431e08a --json

# 仅检查本机（不请求公网地址） / 跳过 systemd 服务检查
/opt/yuandianome/health-check.sh --skip-public
/opt/yuandianome/health-check.sh --skip-services
```

任一检查项失败时脚本退出码为 `1`，全部通过为 `0`，可直接用于发布脚本或自动化流程判断。

首次部署或无这些脚本时，先上传并赋权：

```bash
scp script/deploy/deploy-release.sh script/deploy/db-migrate.sh script/deploy/health-check.sh root@47.239.226.120:/opt/yuandianome/
ssh root@47.239.226.120 "sed -i 's/\r\$//' /opt/yuandianome/deploy-release.sh /opt/yuandianome/db-migrate.sh /opt/yuandianome/health-check.sh && chmod +x /opt/yuandianome/deploy-release.sh /opt/yuandianome/db-migrate.sh /opt/yuandianome/health-check.sh"
```

### 一键部署脚本（推荐）

`script/deploy/deploy-cloud.ps1` 把「关闭调试模式 → 构建打包 → 推送 jar → 启动云服务并校验」串成一个步骤（Windows 开发机执行）。

首次使用先准备本地部署配置（服务器连接信息统一写在 `script/deploy/.env`，该文件已在 `.gitignore` 中忽略，不会提交到代码库）：

```powershell
Copy-Item script\deploy\.env.sample script\deploy\.env
# 编辑 script\deploy\.env 填写 OME_DEPLOY_HOST / OME_DEPLOY_USER / OME_DEPLOY_PASSWORD 等服务器信息
```

`.env` 支持配置项：`OME_DEPLOY_HOST`（必填，云服务器地址）、`OME_DEPLOY_USER`（默认 `root`）、`OME_DEPLOY_SSH_PORT`（默认 `22`）、`OME_DEPLOY_PASSWORD`（SSH 登录密码，未填时读取终端环境变量 `OME_DEPLOY_PASSWORD`）、`OME_DEPLOY_APP_DIR`（默认 `/opt/yuandianome`）、`OME_DEPLOY_REMOTE_TOOL`（可选，remote.js 路径）、`OME_DEPLOY_USE_SSH`（`true` 强制用 ssh/scp）。也可用 `-EnvFile` 指定其他配置文件。`tools/deploy/remote.js` 独立运行时同样读取这份 `.env`（优先级：进程环境变量 > `.env`；可用 `--env-file <路径>` 或 `OME_DEPLOY_ENV_FILE` 指定其他文件），不再包含硬编码的服务器地址或密码。

```powershell
# 默认走完整流程：读取 script/deploy/.env -> 关闭云端调试开关 -> 构建 -> 上传 -> deploy-release.sh 发布并健康检查
powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1

# 临时指定其他服务器（覆盖 .env）
powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1 -Server 1.2.3.4 -User root

# 本次有新增增量 SQL 时一并上传并迁移（先由 db-migrate.sh 自动备份）
powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1 -SqlFiles sql/mysql/ome-refactor-v12.sql

# 复用已构建的 jar（跳过 Maven 构建）
powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1 -SkipBuild -Version 20261230-1649-7df0a82
```

脚本会在发布前把服务器 `/opt/yuandianome/backend.env` 中的 `OME_DEBUG_ADMIN_LOGIN_ENABLED` 与 `OME_DEBUG_MOCK_DEVICE_ONLINE_ENABLED` 显式写为 `false`（修改前自动备份为 `backup/backend.env.<TS>.bak`），发布后用 `devtools-admin` 探测确认调试登录已关闭，并运行 `health-check.sh --version <version>` 校验线上版本。默认优先使用本机 `D:\YuanDianOme\tools\deploy\remote.js` 连接服务器，找不到时回退到 `ssh`/`scp`（可加 `-UseSsh` 强制使用）。脚本自身不保存任何生产密码，服务器连接配置统一来自本地 `script/deploy/.env`。

### 发布步骤（手工分步）

1. 在本地构建带版本号的发布包（Windows）：

   ```powershell
   powershell -ExecutionPolicy Bypass -File script/deploy/build-release.ps1
   ```

   产物为 `yudao-server/target/yudao-server.jar` 与 `yudao-server/target/yudao-server-<version>.jar`，脚本会输出本次的 `version` 和 `commit`。

2. 上传发布包与本次新增的增量 SQL 到服务器 `/tmp/`：

   ```bash
   scp yudao-server/target/yudao-server-<version>.jar root@47.239.226.120:/tmp/
   scp sql/mysql/ome-refactor-v*.sql root@47.239.226.120:/tmp/
   ```

3. 登录服务器，用数据库脚本完成备份与增量迁移（脚本先自动备份，再按顺序执行尚未执行过的 SQL，并写入 `ome_sql_migration` 迁移记录表；任一 SQL 失败会自动恢复本次备份）：

   ```bash
   ssh root@47.239.226.120
   # 备份当前 jar（可选，deploy-release.sh 自身也保留历史版本）
   TS=$(date +%Y%m%d%H%M%S)
   mkdir -p /opt/yuandianome/backup
   cp -a /opt/yuandianome/yudao-server.jar /opt/yuandianome/backup/yudao-server-${TS}.jar

   # 执行前可先只读检查：显示“待执行”或“已执行（跳过）”
   /opt/yuandianome/db-migrate.sh --check /tmp/ome-refactor-v11.sql

   # 备份 + 执行本次新增的增量 SQL（可一次传多个文件，按参数顺序执行）
   /opt/yuandianome/db-migrate.sh --apply /tmp/ome-refactor-v11.sql
   ```

   SQL 必须写成可重复执行前的幂等形式优先（如 `CREATE TABLE IF NOT EXISTS`、先查 `information_schema` 再决定是否 `ALTER`），避免因历史库已存在列/表而失败。手动排查时可使用：

   ```bash
   mysql --default-character-set=utf8mb4 -N -e "USE \`ruoyi-vue-pro\`; SHOW COLUMNS FROM ome_device_setting LIKE 'speaker_volume';"
   ```

4. 发布并重启后端（脚本自动切换版本、重启 `yuandianome-backend`、等待健康检查并校验版本号；失败自动回滚）：

   ```bash
   /opt/yuandianome/deploy-release.sh \
     --jar /tmp/yudao-server-<version>.jar \
     --version <version> \
     --commit <commit>
   ```

5. 验证线上版本与接口（使用健康检查脚本，期望版本与本次发布版本一致；退出码 0 才算通过）：

   ```bash
   /opt/yuandianome/health-check.sh --version <version>
   tail -n 50 /opt/yuandianome/logs/yudao-server.log
   ```

   脚本会同时校验 systemd 服务状态、本机与公网 `health` 返回的 `version`、运营后台页面 HTTP 200 以及本机/公网版本一致性；如需逐项排查，可手动执行：

   ```bash
   curl -s -H 'tenant-id: 1' http://127.0.0.1:48080/app-api/ome/health
   curl -s -H 'tenant-id: 1' https://yuandianome.top/app-api/ome/health
   curl -s -o /dev/null -w '%{http_code}\n' https://yuandianome.top/ome-admin/index.html
   systemctl is-active yuandianome-backend nginx mysql redis-server yuandianome-replay
   ```

   健康检查返回的 `version` 应与本次发布版本一致。

6. 回滚：

   ```bash
   /opt/yuandianome/deploy-release.sh --list
   /opt/yuandianome/deploy-release.sh --rollback <version>
   ```

   如需回滚数据库，使用第 3 步自动备份的 `/opt/yuandianome/backup/ruoyi-vue-pro-<TS>-pre-migrate.sql.gz`：

   ```bash
   /opt/yuandianome/db-migrate.sh --list
   /opt/yuandianome/db-migrate.sh --restore /opt/yuandianome/backup/ruoyi-vue-pro-<TS>-pre-migrate.sql.gz --confirm
   ```

   历史物理 jar 备份保存在 `/opt/yuandianome/backup/`。

### Nginx 代理约定

`/etc/nginx/sites-enabled/yuandianome` 需包含以下转发（完整配置以服务器为准）：

- `/app-api/`、`/admin-api/`、`/ome-admin/` → `http://127.0.0.1:48080`
- WebSocket：`/app-api/ome/vision/voice`、`/app-api/ome/phone-vision/ws`、`/infra/ws` → `http://127.0.0.1:48080`（`Upgrade` / `Connection` 头）
- `/video/` → `http://127.0.0.1:3000/`
- `/healthz` → 直接返回 `200 ok`
- 修改配置后执行 `nginx -t && systemctl reload nginx`

## 微信开发者工具调试配置

配合小程序端 `yuandianome-client/config.js` 使用，仅针对微信开发者工具联调，真机不受影响。

### 调试 admin 登录（`local` profile）

`application-local.yaml` 中配置 `ome.debug.admin-login.*`（生产 `application.yaml` 不配置，代码默认 `enabled=false`）：

| 配置项 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `ome.debug.admin-login.enabled` | `OME_DEBUG_ADMIN_LOGIN_ENABLED` | `true`（仅 `local`） | 是否允许约定登录码直接登录调试账号 |
| `ome.debug.admin-login.login-code` | `OME_DEBUG_ADMIN_LOGIN_CODE` | `devtools-admin` | 约定登录码，需与前端 `DEBUG_ADMIN_LOGIN_CODE` 一致 |
| `ome.debug.admin-login.mobile` | `OME_DEBUG_ADMIN_LOGIN_MOBILE` | `19900001000` | 调试 admin 会员手机号，不存在时首次登录自动创建 |
| `ome.debug.admin-login.nickname` | `OME_DEBUG_ADMIN_LOGIN_NICKNAME` | `admin` | 调试 admin 会员昵称 |

开启后，`POST /app-api/member/auth/weixin-mini-app-login` 传入 `loginCode=devtools-admin` 时不调用真实 `wx.login`，直接登录上述固定 `admin` 调试会员账号。小程序端对应 `config.js` 的 `DEBUG_MODE_IN_DEVTOOLS=true`（仅开发者工具内生效，真机不受影响）。

### 模拟设备保活

`application.yaml` 中配置 `ome.debug.mock-device-online.*`，心跳巡检任务会为模拟设备自动续期心跳，避免被心跳超时巡检置为离线：

| 配置项 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `ome.debug.mock-device-online.enabled` | `OME_DEBUG_MOCK_DEVICE_ONLINE_ENABLED` | `false` | 是否定时续期模拟设备心跳；仅本地调试需要时设为 `true` |
| `ome.debug.mock-device-online.sn-prefix` | `OME_DEBUG_MOCK_DEVICE_SN_PREFIX` | `Ome-DEV-` | 只对 SN 以该前缀开头的已绑定模拟设备生效，不影响真实硬件 |

小程序端在开发者工具「添加设备」页会自动提供模拟设备 `YuanDianOme-DEV`（生成 SN 以 `Ome-DEV-` 开头），免 WiFi 配网直接创建设备。

## 核心接口

小程序登录走会员模块：

- `POST /app-api/member/auth/login` 手机号 + 密码
- `POST /app-api/member/auth/sms-login` 短信登录
- `POST /app-api/member/auth/weixin-mini-app-login` 微信小程序登录
  - 本地调试（`local` profile）约定：`loginCode=devtools-admin` 时直接登录自动创建的 `admin` 调试会员（`19900001000`），可通过 `ome.debug.admin-login.*` 配置，生产环境默认关闭（详见「微信开发者工具调试配置」）
  - 模拟设备保活：`ome.debug.mock-device-online.enabled=true` 时，心跳巡检任务会对序列号以 `Ome-DEV-` 开头的已绑定模拟设备自动续期心跳，使其保持在线；`application.yaml` 默认开启，生产可通过 `OME_DEBUG_MOCK_DEVICE_ONLINE_ENABLED=false` 关闭（详见「微信开发者工具调试配置」）

家庭与设备：

- `GET /app-api/ome/families/{id}/overview`
- `GET /app-api/ome/devices/{id}/shadow`
- `POST /app-api/ome/devices/{id}/install-check`
- `POST /app-api/ome/devices/{id}/commands`

感知与状态：

- `POST /app-api/ome/device/events` 设备事件，Header `X-Ome-Device-Secret`（每设备独立密钥优先，未配置时回退共享密钥）
- `POST /app-api/ome/device/secret/reset?deviceId=<id>` 签发/重置每设备接入密钥（登录用户，明文仅本次返回）
- `POST /app-api/ome/media/upload-intent`
- `POST /app-api/ome/media/callback`
- `GET /app-api/ome/media/list` 设备回放列表：按开门会话关联设备上传到回看服务的最终 MP4（每次开门一个视频）
- `GET /app-api/ome/media/replay/{videoId}/stream` 开门录像回放代理（支持 Range，需登录）
- `GET /app-api/ome/sessions/{id}`
- `GET /app-api/ome/inventory?filter=expiring|pending`
- `POST /app-api/ome/inventory/items`
- `POST /app-api/ome/clarifications/{id}/answer`

决策与执行：

- `GET /app-api/ome/recipes/daily-suggestions`
- `POST /app-api/ome/recipes/check-dish`
- `GET|POST /app-api/ome/shopping-list`
- `POST /app-api/ome/voice/text`

运营后台：

- 页面：工作台、设备中心 / 影子 / 告警 / OTA、用户家庭、开门会话、识别事件、待确认、家庭食材、语音、纠错回流、云配额、管道健康、订阅、补货订单、售后工单、隐私审计、运营账号、操作日志、系统设置
- `GET /admin-api/ome/admin/snapshot` 运营台全量数据
- `GET /admin-api/ome/admin/dashboard` 工作台指标
- 处理动作：关闭告警、催办待确认、审核纠错、续费提醒、到货核销、推送固件、完成工单、补偿会话、重试管道、安装自检、更新设置

场景与商业化：

- `GET /app-api/ome/alerts`
- `GET /app-api/ome/reports?period=week|month|year` 饮食报告（周/月/年）
- `GET /app-api/ome/reports?period=custom&startDate=yyyy-MM-dd&endDate=yyyy-MM-dd` 饮食报告（自定义时间段，结束日期不晚于今天，最长 366 天）
- `GET /app-api/ome/subscription`

## 后续可按需迁移的芋道模块

完整版仓库：[YunaiV/ruoyi-vue-pro](https://github.com/YunaiV/ruoyi-vue-pro) 的 `master-jdk17` 分支。

- 支付：`yudao-module-pay`
- 物联网：`yudao-module-iot`
- 微信公众号：`yudao-module-mp`

迁移方法见 [芋道迁移文档](https://doc.iocoder.cn/migrate-module/)。

## 开源协议

底座代码来自芋道 / ruoyi-vue-pro，遵循 MIT License。详见 [LICENSE](LICENSE)。
