#!/bin/bash
# 生产环境数据库备份 / 增量迁移 / 恢复脚本（在服务器上以 root 执行）
#
# 目录约定：
#   /opt/yuandianome/backend.env                  数据库连接等环境变量（chmod 600）
#   /opt/yuandianome/backup/                      数据库备份目录
#   /opt/yuandianome/backup/ruoyi-vue-pro-<TS>.sql.gz
#   ome_sql_migration 表                          记录已执行过的 SQL（文件名 + sha256），避免重复执行
#
# 用法：
#   db-migrate.sh --backup [--label <标签>]
#   db-migrate.sh --apply <sql文件> [<sql文件> ...] [--no-auto-restore]
#   db-migrate.sh --restore <备份文件.sql.gz> --confirm
#   db-migrate.sh --list
#   db-migrate.sh --check <sql文件> [<sql文件> ...]
#
# 说明：
#   --apply 会先自动备份整个数据库，再按顺序执行尚未执行过的 SQL；
#   每个 SQL 执行成功后写入 ome_sql_migration；任一 SQL 执行失败会自动恢复本次备份并退出非零。
#   数据库连接信息从 backend.env 读取（SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_* 或 MYSQL_*），
#   也可用环境变量 OME_DB_HOST / OME_DB_PORT / OME_DB_NAME / OME_DB_USER / OME_DB_PASSWORD 覆盖。
set -euo pipefail

APP_DIR=${APP_DIR:-/opt/yuandianome}
BACKUP_DIR=${BACKUP_DIR:-$APP_DIR/backup}
ENV_FILE=${ENV_FILE:-$APP_DIR/backend.env}
BACKUP_KEEP=${BACKUP_KEEP:-10}
MIGRATION_TABLE=ome_sql_migration

usage() {
  sed -n '2,22p' "$0"
  exit 1
}

log() {
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*"
}

# 从 backend.env 读取指定 key 的值（兼容 export 前缀与引号）
env_get() {
  local key="$1" value="${2:-}"
  if [ -f "$ENV_FILE" ]; then
    local line
    line=$(grep -E "^[[:space:]]*(export[[:space:]]+)?${key}=" "$ENV_FILE" | tail -n 1 || true)
    if [ -n "$line" ]; then
      value="${line#*=}"
      value="${value%$'\r'}"
      value="${value#\"}"
      value="${value%\"}"
      value="${value#\'}"
      value="${value%\'}"
    fi
  fi
  printf '%s' "$value"
}

# 解析 jdbc:mysql://host:port/db?... 形式的 URL，输出 host port db（以 | 分隔）
parse_jdbc_url() {
  local url="$1"
  local rest="${url#jdbc:mysql://}"
  rest="${rest%%\?*}"
  local hostport="${rest%%/*}"
  local db="${rest#*/}"
  db="${db%%\?*}"
  local host="${hostport%%:*}"
  local port='3306'
  if [ "$hostport" != "$host" ]; then
    port="${hostport#*:}"
  fi
  printf '%s|%s|%s' "$host" "$port" "$db"
}

# 加载数据库连接信息
load_db_config() {
  local jdbc_url='' jdbc_user='' jdbc_pass=''
  jdbc_url=$(env_get SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_URL '')
  if [ -z "$jdbc_url" ]; then
    jdbc_url=$(env_get SPRING_DATASOURCE_URL '')
  fi
  jdbc_user=$(env_get SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_USERNAME '')
  if [ -z "$jdbc_user" ]; then
    jdbc_user=$(env_get SPRING_DATASOURCE_USERNAME '')
  fi
  jdbc_pass=$(env_get SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD '')
  if [ -z "$jdbc_pass" ]; then
    jdbc_pass=$(env_get SPRING_DATASOURCE_PASSWORD '')
  fi

  DB_HOST=$(env_get MYSQL_HOST '127.0.0.1')
  DB_PORT=$(env_get MYSQL_PORT '3306')
  DB_NAME=$(env_get MYSQL_DATABASE 'ruoyi-vue-pro')
  DB_USER=$(env_get MYSQL_USER 'root')
  DB_PASSWORD=$(env_get MYSQL_PASSWORD '')
  if [ -z "$DB_PASSWORD" ]; then
    DB_PASSWORD=$(env_get MYSQL_ROOT_PASSWORD '')
  fi

  if [ -n "$jdbc_url" ]; then
    local parsed host port name
    parsed=$(parse_jdbc_url "$jdbc_url")
    host=${parsed%%|*}
    port=${parsed#*|}; port=${port%%|*}
    name=${parsed##*|}
    [ -n "$host" ] && DB_HOST="$host"
    [ -n "$port" ] && DB_PORT="$port"
    [ -n "$name" ] && DB_NAME="$name"
    [ -n "$jdbc_user" ] && DB_USER="$jdbc_user"
    [ -n "$jdbc_pass" ] && DB_PASSWORD="$jdbc_pass"
  fi

  # 显式环境变量优先级最高
  DB_HOST=${OME_DB_HOST:-$DB_HOST}
  DB_PORT=${OME_DB_PORT:-$DB_PORT}
  DB_NAME=${OME_DB_NAME:-$DB_NAME}
  DB_USER=${OME_DB_USER:-$DB_USER}
  DB_PASSWORD=${OME_DB_PASSWORD:-$DB_PASSWORD}
}

MYSQL_CNF=''

setup_mysql_cnf() {
  MYSQL_CNF=$(mktemp)
  chmod 600 "$MYSQL_CNF"
  local escaped_pass="${DB_PASSWORD//\\/\\\\}"
  escaped_pass="${escaped_pass//\"/\\\"}"
  {
    echo '[client]'
    echo "host=$DB_HOST"
    echo "port=$DB_PORT"
    echo "user=$DB_USER"
    if [ -n "$escaped_pass" ]; then
      echo "password=\"$escaped_pass\""
    fi
    echo 'default-character-set=utf8mb4'
  } > "$MYSQL_CNF"
}

cleanup() {
  [ -n "$MYSQL_CNF" ] && rm -f "$MYSQL_CNF"
}
trap cleanup EXIT

mysql_exec() {
  mysql --defaults-extra-file="$MYSQL_CNF" --database="$DB_NAME" "$@"
}

validate_sql_file() {
  local file="$1"
  if [ ! -f "$file" ]; then
    echo "SQL 文件不存在：$file" >&2
    return 1
  fi
  if [ ! -s "$file" ]; then
    echo "SQL 文件为空：$file" >&2
    return 1
  fi
  local name
  name=$(basename "$file")
  if [[ ! "$name" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "SQL 文件名不合法（仅允许字母、数字、点、下划线、中划线）：$name" >&2
    return 1
  fi
}

ensure_migration_table() {
  mysql_exec -e "
CREATE TABLE IF NOT EXISTS ${MIGRATION_TABLE} (
  id bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  filename varchar(255) NOT NULL COMMENT 'SQL 文件名',
  sha256 char(64) NOT NULL COMMENT 'SQL 文件 SHA256',
  applied_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '执行时间',
  backup_file varchar(255) DEFAULT NULL COMMENT '执行前备份文件',
  PRIMARY KEY (id),
  UNIQUE KEY uk_filename (filename)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数据库迁移执行记录';
" >/dev/null
}

# 查询某 SQL 文件已执行记录的 sha256（无记录时输出空）
migration_sha() {
  local name="$1"
  mysql_exec -N -B -e "SELECT sha256 FROM ${MIGRATION_TABLE} WHERE filename='${name}' LIMIT 1;" 2>/dev/null || true
}

file_sha() {
  sha256sum "$1" | awk '{print $1}'
}

# 只读检查 SQL 是否已执行：0=需要执行 2=已执行 1=参数/文件异常
check_sql_file() {
  local file="$1"
  validate_sql_file "$file" || return 1
  local name sha recorded
  name=$(basename "$file")
  sha=$(file_sha "$file")
  ensure_migration_table
  recorded=$(migration_sha "$name")
  if [ -z "$recorded" ]; then
    echo "待执行：$name"
    return 0
  fi
  if [ "$recorded" = "$sha" ]; then
    echo "已执行：$name（跳过）"
    return 2
  fi
  echo "文件名相同但内容已变化：$name（已执行 sha256=${recorded}，当前 sha256=${sha}），请使用新的文件名（如升级版本号后缀）" >&2
  return 1
}

LAST_BACKUP_FILE=''

backup_database() {
  local label="${1:-}"
  mkdir -p "$BACKUP_DIR"
  local ts
  ts=$(date +%Y%m%d%H%M%S)
  local suffix="$ts"
  if [ -n "$label" ]; then
    label="${label//[^A-Za-z0-9._-]/_}"
    suffix="${ts}-${label}"
  fi
  local out="$BACKUP_DIR/${DB_NAME}-${suffix}.sql.gz"
  log "备份数据库 ${DB_NAME} -> $out"
  if ! mysqldump --defaults-extra-file="$MYSQL_CNF" \
    --single-transaction --routines --triggers --events \
    --default-character-set=utf8mb4 "$DB_NAME" | gzip > "$out"; then
    rm -f "$out"
    echo "数据库备份失败" >&2
    exit 1
  fi
  if [ ! -s "$out" ]; then
    rm -f "$out"
    echo "数据库备份文件为空：$out" >&2
    exit 1
  fi
  LAST_BACKUP_FILE="$out"
  prune_backups
}

prune_backups() {
  local keep=$((BACKUP_KEEP > 0 ? BACKUP_KEEP : 1))
  local f
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    log "清理旧备份：$(basename "$f")"
    rm -f "$f"
  done < <(ls -t "$BACKUP_DIR"/"${DB_NAME}"-*.sql.gz 2>/dev/null | tail -n +"$((keep + 1))" || true)
}

restore_database() {
  local file="$1"
  if [ ! -f "$file" ] || [ ! -s "$file" ]; then
    echo "备份文件不存在或为空：$file" >&2
    exit 1
  fi
  if ! gzip -t "$file" 2>/dev/null; then
    echo "备份文件损坏（gzip 校验失败）：$file" >&2
    exit 1
  fi
  log "恢复数据库 ${DB_NAME} <- $file"
  if ! gunzip -c "$file" | mysql --defaults-extra-file="$MYSQL_CNF" --default-character-set=utf8mb4 "$DB_NAME"; then
    echo "数据库恢复失败：$file" >&2
    exit 1
  fi
  log "数据库恢复完成"
}

apply_sql_files() {
  local auto_restore="$1"
  shift
  local files=("$@")
  if [ "${#files[@]}" -eq 0 ]; then
    echo "未指定 SQL 文件" >&2
    usage
  fi

  ensure_migration_table

  # 预检：全部通过才开始备份/执行
  local pending=()
  local file name sha recorded rc
  for file in "${files[@]}"; do
    validate_sql_file "$file" || exit 1
    name=$(basename "$file")
    sha=$(file_sha "$file")
    recorded=$(migration_sha "$name")
    if [ -z "$recorded" ]; then
      pending+=("$file")
    elif [ "$recorded" = "$sha" ]; then
      log "跳过已执行：$name"
    else
      echo "文件名相同但内容已变化：$name（已执行 sha256=${recorded}，当前 sha256=${sha}），请使用新的文件名（如升级版本号后缀）" >&2
      exit 1
    fi
  done

  if [ "${#pending[@]}" -eq 0 ]; then
    log "没有需要执行的新 SQL，数据库无需变更"
    return 0
  fi

  backup_database 'pre-migrate'
  local backup_file="$LAST_BACKUP_FILE"
  log "执行前备份完成：$backup_file"

  for file in "${pending[@]}"; do
    name=$(basename "$file")
    sha=$(file_sha "$file")
    log "执行 SQL：$name"
    if ! mysql_exec < "$file"; then
      echo "执行失败：$name" >&2
      if [ "$auto_restore" = "1" ]; then
        log "自动恢复执行前备份：$backup_file"
        restore_database "$backup_file" || true
      else
        echo "未开启自动恢复，请手动执行：$0 --restore $backup_file --confirm" >&2
      fi
      exit 1
    fi
    mysql_exec -e "INSERT INTO ${MIGRATION_TABLE} (filename, sha256, backup_file) VALUES ('${name}', '${sha}', '$(basename "$backup_file")');"
    log "执行成功：$name"
  done

  log "数据库迁移完成，执行前备份：$backup_file"
}

list_status() {
  echo "数据库：${DB_USER}@${DB_HOST}:${DB_PORT}/${DB_NAME}"
  echo "备份目录：$BACKUP_DIR"
  echo "----- 已执行的迁移 -----"
  ensure_migration_table
  mysql_exec -e "SELECT filename, LEFT(sha256, 12) AS sha256_12, applied_at, backup_file FROM ${MIGRATION_TABLE} ORDER BY id;" || true
  echo "----- 最近备份 -----"
  if [ ! -d "$BACKUP_DIR" ]; then
    echo "(无备份目录)"
    return
  fi
  local found=0 f
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    found=1
    printf '%s  %s\n' "$(du -h "$f" | cut -f1)" "$(basename "$f")"
  done < <(ls -t "$BACKUP_DIR"/"${DB_NAME}"-*.sql.gz 2>/dev/null || true)
  [ "$found" = "1" ] || echo "(无数据库备份)"
}

ACTION=""
LABEL=""
AUTO_RESTORE=1
RESTORE_FILE=""
CONFIRM=0
FILES=()

while [ $# -gt 0 ]; do
  case "$1" in
    --backup) ACTION="backup"; shift ;;
    --apply) ACTION="apply"; shift
      while [ $# -gt 0 ] && [[ "$1" != --* ]]; do FILES+=("$1"); shift; done ;;
    --sql) ACTION="apply"; FILES+=("$2"); shift 2 ;;
    --check) ACTION="check"; shift
      while [ $# -gt 0 ] && [[ "$1" != --* ]]; do FILES+=("$1"); shift; done ;;
    --restore) ACTION="restore"; RESTORE_FILE="$2"; shift 2 ;;
    --confirm) CONFIRM=1; shift ;;
    --list) ACTION="list"; shift ;;
    --label) LABEL="$2"; shift 2 ;;
    --no-auto-restore) AUTO_RESTORE=0; shift ;;
    -h|--help) usage ;;
    *) echo "未知参数：$1" >&2; usage ;;
  esac
done

if [ -z "$ACTION" ]; then
  usage
fi
if ! command -v mysql >/dev/null 2>&1 || ! command -v mysqldump >/dev/null 2>&1; then
  echo "未找到 mysql / mysqldump 客户端" >&2
  exit 1
fi

load_db_config
setup_mysql_cnf

case "$ACTION" in
  backup)
    backup_database "$LABEL"
    log "备份完成：$LAST_BACKUP_FILE"
    ;;
  apply)
    apply_sql_files "$AUTO_RESTORE" "${FILES[@]}"
    ;;
  check)
    if [ "${#FILES[@]}" -eq 0 ]; then
      echo "未指定 SQL 文件" >&2
      usage
    fi
    rc=0
    for f in "${FILES[@]}"; do
      set +e
      check_sql_file "$f"
      code=$?
      set -e
      [ "$code" -eq 1 ] && rc=1
    done
    exit "$rc"
    ;;
  restore)
    if [ "$CONFIRM" != "1" ]; then
      echo "恢复数据库会覆盖当前数据，请确认后追加 --confirm 参数" >&2
      exit 1
    fi
    restore_database "$RESTORE_FILE"
    ;;
  list)
    list_status
    ;;
esac
