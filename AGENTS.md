# 项目代理规则（AGENTS.md）

本文件是面向**所有 AI 编码代理/模型**的通用工程规则，不依赖特定 IDE 或工具（Cursor、Claude Code、Codex、Copilot 或其他模型均应遵守）。如果本文件与其他说明冲突，以本文件中的部署规则为准。

## 后台服务部署规则：默认正式环境

当用户要求部署、发布、更新、上线后台服务（`yuandianome-backend`）时：

1. **默认就是正式环境（生产）**：直接按生产发布流程部署到云服务器 `47.239.226.120`。
2. **不要先反问环境**：不要问“部署测试还是正式环境”，默认按正式环境执行。
3. **不要用本地替代部署**：只在本机构建、本地启动、或仅打印部署命令让用户手动执行，都不算完成部署；必须实际完成到云服务器的部署与线上验证。
4. 只有当用户在请求中**明确说明**要部署到测试/本地/其他环境时，才按用户指定的环境执行。

### 生产环境信息

- 服务器：`47.239.226.120`（阿里云，`root` 登录；密码由运维线下保管，禁止写入代码库、脚本或任何文件）
- 域名：`https://yuandianome.top`
- 部署目录：`/opt/yuandianome`
- 后端服务：systemd `yuandianome-backend`，监听 `127.0.0.1:48080`
- 环境变量：`/opt/yuandianome/backend.env`
- 详细环境说明见 `README.md` 的「生产部署与版本管理」章节。

### 标准发布流程（必须按顺序执行）

> 一键脚本（推荐）：首次使用先将 `script/deploy/.env.sample` 复制为 `script/deploy/.env` 并填写服务器信息（`.env` 已在 `.gitignore` 中忽略，禁止提交到代码库；`OME_DEPLOY_HOST` / `OME_DEPLOY_USER` / `OME_DEPLOY_SSH_PORT` / `OME_DEPLOY_PASSWORD` / `OME_DEPLOY_APP_DIR` 等连接配置统一由该文件管理，`tools/deploy/remote.js` 与脚本共用同一份）。随后在 `yuandianome-backend` 目录执行 `powershell -ExecutionPolicy Bypass -File script/deploy/deploy-cloud.ps1`，脚本读取 `.env` 中的配置，依次完成「关闭云端调试模式（`backend.env` 写 `OME_DEBUG_ADMIN_LOGIN_ENABLED=false`、`OME_DEBUG_MOCK_DEVICE_ONLINE_ENABLED=false`）→ 构建打包 → 推送 jar → 启动云服务并校验调试登录关闭与健康检查」。有增量 SQL 时加 `-SqlFiles <sql路径>`。以下是等价的手工分步流程。

1. 在本地构建带版本号的发布包（在 `yuandianome-backend` 目录下）：
   ```powershell
   powershell -ExecutionPolicy Bypass -File script/deploy/build-release.ps1
   ```
   记下脚本输出的 `version` 与 `commit`。
2. 上传 `yudao-server/target/yudao-server-<version>.jar` 与本次新增的增量 SQL 到服务器 `/tmp/`（若 `db-migrate.sh` / `health-check.sh` 尚未在服务器上，同时上传 `script/deploy/db-migrate.sh`、`script/deploy/health-check.sh` 到 `/opt/yuandianome/` 并 `chmod +x`）。
3. 登录服务器，使用数据库脚本 `/opt/yuandianome/db-migrate.sh` 完成备份与增量迁移（**不要手动裸跑 mysql**）：
   ```bash
   # 首次部署或无该脚本时先上传：scp script/deploy/db-migrate.sh root@47.239.226.120:/opt/yuandianome/
   # 只读检查：显示“待执行”或“已执行（跳过）”
   /opt/yuandianome/db-migrate.sh --check /tmp/<增量SQL>.sql
   # 自动备份数据库 + 按顺序执行尚未执行过的 SQL + 记录到 ome_sql_migration 表；失败自动恢复本次备份
   /opt/yuandianome/db-migrate.sh --apply /tmp/<增量SQL>.sql
   ```
   脚本从 `/opt/yuandianome/backend.env` 读取数据库连接，自动写入迁移记录表 `ome_sql_migration`（按文件名 + sha256 去重），备份落到 `/opt/yuandianome/backup/ruoyi-vue-pro-<TS>-pre-migrate.sql.gz`。已执行过的 SQL 禁止修改文件内容（需新文件名）；需要查看/恢复时用 `--list` 与 `--restore <备份> --confirm`。执行前也建议备份当前 jar 到 `/opt/yuandianome/backup/`。
4. 调用服务器上的版本发布脚本安装新版本（原子切换符号链接、重启服务、轮询健康检查并校验 `version`，失败自动回滚）：
   ```bash
   /opt/yuandianome/deploy-release.sh \
     --jar /tmp/yudao-server-<version>.jar \
     --version <version> \
     --commit <commit>
   ```
5. 使用线上健康检查脚本验证（**必须退出码为 0**，把 `<version>` 换成本次发布版本）：
   ```bash
   /opt/yuandianome/health-check.sh --version <version>
   tail -n 50 /opt/yuandianome/logs/yudao-server.log
   ```
   脚本会校验：systemd 服务 `yuandianome-backend nginx mysql redis-server yuandianome-replay` 均为 active、本机与公网 `/app-api/ome/health` 返回 `status=ok` 且 `version` 等于期望版本、运营后台页面返回 200、本机与公网版本一致。首次部署或无脚本时先上传 `script/deploy/health-check.sh` 到 `/opt/yuandianome/` 并 `chmod +x`。也可加 `--json` 输出机器可读结果，排查时可手动执行 `curl -s -H 'tenant-id: 1' https://yuandianome.top/app-api/ome/health` 与 `systemctl is-active ...`。
6. 若健康检查失败或线上异常，立即回滚（发布脚本失败会自动回滚）：
   ```bash
   /opt/yuandianome/deploy-release.sh --list
   /opt/yuandianome/deploy-release.sh --rollback <version>
   # 如需回滚数据库
   /opt/yuandianome/db-migrate.sh --list
   /opt/yuandianome/db-migrate.sh --restore /opt/yuandianome/backup/ruoyi-vue-pro-<TS>-pre-migrate.sql.gz --confirm
   ```

### 禁止事项

- 禁止把生产密码、密钥、`backend.env` 内容写入代码库或任何文件。
- 禁止把测试库、本地数据库或本地配置当作生产数据发布。
- 禁止在未备份数据库的情况下执行线上 SQL（统一走 `db-migrate.sh --apply`，脚本会自动先备份）。
- 禁止修改已由 `ome_sql_migration` 记录过的 SQL 文件内容（需要变更请新增 SQL 文件）。
- 禁止只做本地验证就声称“已部署”。

## 其他工程约定

- 部署脚本：`script/deploy/build-release.ps1`（构建）、`script/deploy/deploy-release.sh`（服务器端发布/回滚/列表）、`script/deploy/db-migrate.sh`（服务器端数据库备份/增量迁移/恢复）、`script/deploy/health-check.sh`（服务器端线上健康检查）。
- 本地联调与打桩数据约定见 `README.md` 的「本地启动」章节。
