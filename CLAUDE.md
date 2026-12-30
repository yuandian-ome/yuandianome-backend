# CLAUDE.md

本项目的代理规则以仓库根目录下的 `AGENTS.md` 为准，请先完整阅读并严格遵守其中的规则。

## 重要：后台服务部署默认正式环境

当用户要求部署/发布/更新/上线后台服务时，**默认直接按正式环境部署到云服务器 `47.239.226.120`**，不要反问“测试还是正式”，不要用本地构建/本地启动代替部署。

数据库变更统一使用服务器端脚本 `/opt/yuandianome/db-migrate.sh`（源码 `script/deploy/db-migrate.sh`）：`--apply <sql>` 自动先备份、按顺序执行未执行过的 SQL、记录到 `ome_sql_migration` 表，失败自动恢复；`--restore <备份> --confirm` 恢复备份；`--list` 查看迁移与备份。

线上健康检查统一使用 `/opt/yuandianome/health-check.sh --version <version>`（源码 `script/deploy/health-check.sh`，退出码 0 才算通过），校验 systemd 服务、本机/公网 `/app-api/ome/health` 与版本、运营后台页面及版本一致性；支持 `--json`、`--skip-public`、`--skip-services`。

完整生产信息、标准发布流程（构建 → 上传 → `db-migrate.sh --apply` 备份并执行增量 SQL → `deploy-release.sh` 发布 → `health-check.sh --version <version>` 线上健康检查 → 失败回滚）和禁止事项，全部见 `AGENTS.md` 与 `README.md` 的「生产部署与版本管理」章节。
