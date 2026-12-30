#!/bin/bash
# 生产环境后端版本发布 / 回滚 / 查看脚本（在服务器上以 root 执行）
#
# 目录约定：
#   /opt/yuandianome/releases/yudao-server-<version>.jar   各版本发布包
#   /opt/yuandianome/yudao-server.jar -> releases/...      当前生效版本（符号链接，systemd 指向它）
#   /opt/yuandianome/VERSION                               当前生效版本信息
#
# 用法：
#   deploy-release.sh --jar <jar路径> --version <版本号> [--commit <commit>] [--build-time <时间>] [--keep 5]
#   deploy-release.sh --rollback <版本号>
#   deploy-release.sh --list
set -euo pipefail

APP_DIR=${APP_DIR:-/opt/yuandianome}
RELEASE_DIR=$APP_DIR/releases
CURRENT_LINK=$APP_DIR/yudao-server.jar
VERSION_FILE=$APP_DIR/VERSION
SERVICE=${SERVICE:-yuandianome-backend}
BASE_URL=${BASE_URL:-http://127.0.0.1:48080}
READY_URL="$BASE_URL/ome-admin/index.html"
API_HEALTH_URL="$BASE_URL/app-api/ome/health"
KEEP=${KEEP:-5}

usage() {
  sed -n '2,14p' "$0"
  exit 1
}

current_jar() {
  if [ -L "$CURRENT_LINK" ]; then
    readlink -f "$CURRENT_LINK"
  else
    echo ''
  fi
}

normalize_legacy_jar() {
  mkdir -p "$RELEASE_DIR"
  if [ -e "$CURRENT_LINK" ] && [ ! -L "$CURRENT_LINK" ]; then
    local legacy="$RELEASE_DIR/yudao-server-legacy-$(date +%Y%m%d%H%M%S).jar"
    echo "检测到旧版普通 jar 文件，归档为 $(basename "$legacy")"
    mv "$CURRENT_LINK" "$legacy"
  fi
}

switch_link() {
  local target="$1"
  ln -sfn "$target" "$APP_DIR/.yudao-server.jar.tmp"
  mv -Tf "$APP_DIR/.yudao-server.jar.tmp" "$CURRENT_LINK"
}

restart_service() {
  systemctl stop "$SERVICE" || true
  systemctl start "$SERVICE"
}

wait_ready() {
  local expected_version="$1"
  local ready=0
  for i in $(seq 1 90); do
    local code
    code=$(curl -s -m 3 -o /dev/null -w '%{http_code}' "$READY_URL" || true)
    if [ "$code" = "200" ]; then
      local health
      health=$(curl -s -m 3 -H 'tenant-id: 1' "$API_HEALTH_URL" || true)
      if [ -z "$expected_version" ] || echo "$health" | grep -q "\"version\":\"${expected_version}\""; then
        echo "后端已就绪（第 ${i} 次探测）：$health"
        ready=1
        break
      fi
    fi
    sleep 2
  done
  [ "$ready" = "1" ]
}

write_meta() {
  local version="$1" commit="$2" build_time="$3" jar_path="$4" sha256="$5"
  local now
  now=$(date '+%Y-%m-%d %H:%M:%S %z')
  cat > "$VERSION_FILE" <<EOF
version=$version
commit=$commit
buildTime=$build_time
deployedAt=$now
jar=$jar_path
sha256=$sha256
EOF
  cat > "$RELEASE_DIR/yudao-server-${version}.info" <<EOF
version=$version
commit=$commit
buildTime=$build_time
deployedAt=$now
jar=$jar_path
sha256=$sha256
EOF
}

prune_releases() {
  local current
  current=$(current_jar)
  local old=()
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    if [ "$(readlink -f "$f")" != "$current" ]; then
      old+=("$f")
    fi
  done < <(ls -t "$RELEASE_DIR"/yudao-server-*.jar 2>/dev/null || true)
  # 当前版本占 1 个名额，历史版本保留 KEEP-1 个
  local keep_old=$((KEEP > 1 ? KEEP - 1 : 0))
  local idx=0
  for f in "${old[@]}"; do
    idx=$((idx + 1))
    if [ "$idx" -gt "$keep_old" ]; then
      echo "清理旧版本：$(basename "$f")"
      rm -f "$f" "${f%.jar}.info"
    fi
  done
}

list_releases() {
  local current
  current=$(current_jar)
  echo "当前生效：${current:-无}"
  echo "发布目录：$RELEASE_DIR"
  echo "-----"
  if [ ! -d "$RELEASE_DIR" ]; then
    echo "(无发布包)"
    return
  fi
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    local mark=' '
    [ "$(readlink -f "$f")" = "$current" ] && mark='*'
    local info="${f%.jar}.info"
    local commit='-' deployed='-'
    if [ -f "$info" ]; then
      commit=$(grep -E '^commit=' "$info" | cut -d= -f2- || true)
      deployed=$(grep -E '^deployedAt=' "$info" | cut -d= -f2- || true)
    fi
    printf '%s %-46s %8s  %s  deployed=%s\n' "$mark" "$(basename "$f")" "$(du -h "$f" | cut -f1)" "$commit" "$deployed"
  done < <(ls -t "$RELEASE_DIR"/yudao-server-*.jar 2>/dev/null || true)
}

install_release() {
  local jar_path="$1" version="$2" commit="$3" build_time="$4"
  if [ ! -s "$jar_path" ]; then
    echo "发布包不存在或为空：$jar_path" >&2
    exit 1
  fi
  if [[ ! "$version" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "版本号不合法（仅允许字母、数字、点、下划线、中划线）：$version" >&2
    exit 1
  fi
  normalize_legacy_jar

  local release_jar="$RELEASE_DIR/yudao-server-${version}.jar"
  local prev_jar
  prev_jar=$(current_jar)

  echo "=== 安装发布包 ==="
  install -m 644 "$jar_path" "$release_jar"
  local sha256
  sha256=$(sha256sum "$release_jar" | awk '{print $1}')
  write_meta "$version" "$commit" "$build_time" "$release_jar" "$sha256"

  echo "=== 切换当前版本 -> $version ==="
  switch_link "$release_jar"
  restart_service

  echo "=== 等待健康检查 ==="
  if ! wait_ready "$version"; then
    echo "健康检查失败，回滚到上一个版本" >&2
    if [ -n "$prev_jar" ] && [ -s "$prev_jar" ]; then
      switch_link "$prev_jar"
      restart_service
      local prev_version
      prev_version=$(basename "$prev_jar" .jar)
      prev_version=${prev_version#yudao-server-}
      wait_ready "" || true
      echo "已回滚到：$prev_version"
    fi
    exit 1
  fi

  prune_releases
  echo "=== 发布完成 ==="
  cat "$VERSION_FILE"
}

rollback_release() {
  local version="$1"
  if [[ ! "$version" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "版本号不合法：$version" >&2
    exit 1
  fi
  local target="$RELEASE_DIR/yudao-server-${version}.jar"
  if [ ! -s "$target" ]; then
    echo "目标版本不存在：$target" >&2
    echo "可用版本："
    list_releases
    exit 1
  fi
  local prev_jar
  prev_jar=$(current_jar)
  if [ "$prev_jar" = "$target" ]; then
    echo "当前已是版本 $version，无需回滚"
    exit 0
  fi

  local info="$RELEASE_DIR/yudao-server-${version}.info"
  local commit='-' build_time='-' sha256
  sha256=$(sha256sum "$target" | awk '{print $1}')
  if [ -f "$info" ]; then
    commit=$(grep -E '^commit=' "$info" | cut -d= -f2- || true)
    build_time=$(grep -E '^buildTime=' "$info" | cut -d= -f2- || true)
  fi

  echo "=== 回滚到版本 $version ==="
  switch_link "$target"
  write_meta "$version" "$commit" "$build_time" "$target" "$sha256"
  restart_service

  if ! wait_ready "$version"; then
    echo "回滚后健康检查失败，恢复原版本" >&2
    if [ -n "$prev_jar" ] && [ -s "$prev_jar" ]; then
      switch_link "$prev_jar"
      restart_service
    fi
    exit 1
  fi
  echo "=== 回滚完成 ==="
  cat "$VERSION_FILE"
}

ACTION=""
JAR_PATH=""
VERSION=""
COMMIT="unknown"
BUILD_TIME="unknown"
ROLLBACK_VERSION=""

while [ $# -gt 0 ]; do
  case "$1" in
    --jar) JAR_PATH="$2"; shift 2 ;;
    --version) VERSION="$2"; shift 2 ;;
    --commit) COMMIT="$2"; shift 2 ;;
    --build-time) BUILD_TIME="$2"; shift 2 ;;
    --keep) KEEP="$2"; shift 2 ;;
    --rollback) ACTION="rollback"; ROLLBACK_VERSION="$2"; shift 2 ;;
    --list) ACTION="list"; shift ;;
    -h|--help) usage ;;
    *) echo "未知参数：$1" >&2; usage ;;
  esac
done

case "$ACTION" in
  list)
    list_releases
    ;;
  rollback)
    rollback_release "$ROLLBACK_VERSION"
    ;;
  *)
    if [ -z "$JAR_PATH" ] || [ -z "$VERSION" ]; then
      usage
    fi
    install_release "$JAR_PATH" "$VERSION" "$COMMIT" "$BUILD_TIME"
    ;;
esac
