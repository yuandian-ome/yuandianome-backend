# Copilot 指令

本仓库的通用代理规则见根目录 `AGENTS.md`，请遵守其中全部约定。

后台服务（`yuandianome-backend`）的部署规则：**默认正式环境（生产）**，直接部署到云服务器 `47.239.226.120`，不要反问测试/正式环境，不要只做本地构建或本地启动就声称已部署。标准流程：`script/deploy/build-release.ps1` 构建 → 上传 jar 与增量 SQL 到 `/tmp/` → 用 `/opt/yuandianome/db-migrate.sh --apply <sql>` 备份并执行增量 SQL（记录到 `ome_sql_migration` 表，失败自动恢复）→ `/opt/yuandianome/deploy-release.sh` 发布 → `/opt/yuandianome/health-check.sh --version <version>` 线上健康检查（退出码 0 才算通过，校验服务、本机/公网 health、运营后台页面与版本一致性）→ 失败用 `--rollback` 或 `db-migrate.sh --restore <备份> --confirm` 回滚。详见 `AGENTS.md` 与 `README.md`「生产部署与版本管理」。
