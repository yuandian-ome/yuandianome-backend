#!/bin/bash
# 生产环境线上健康检查脚本（在服务器上执行，也可在本地通过公网地址检查）
#
# 检查项：
#   1. systemd 服务是否 active：yuandianome-backend、nginx、mysql、redis-server、yuandianome-replay
#   2. 本机后端健康检查：http://127.0.0.1:48080/app-api/ome/health（Header tenant-id: 1）
#   3. 公网后端健康检查：https://yuandianome.top/app-api/ome/health
#   4. 运营后台页面：https://yuandianome.top/ome-admin/index.html 返回 200
#   5. 期望版本校验：--version 指定的版本（未指定时取 /opt/yuandianome/VERSION 的 version）必须与 health 返回一致
#
# 用法：
#   health-check.sh [--version <期望版本>] [--skip-public] [--skip-services] [--json] [--timeout 5]
#
# 退出码：0 全部通过；1 存在失败项。
set -euo pipefail

APP_DIR=${APP_DIR:-/opt/yuandianome}
VERSION_FILE=${VERSION_FILE:-$APP_DIR/VERSION}
LOCAL_BASE_URL=${LOCAL_BASE_URL:-http://127.0.0.1:48080}
PUBLIC_BASE_URL=${PUBLIC_BASE_URL:-https://yuandianome.top}
SERVICES=${SERVICES:-"yuandianome-backend nginx mysql redis-server yuandianome-replay"}
EXPECTED_VERSION=""
SKIP_PUBLIC=0
SKIP_SERVICES=0
JSON=0
TIMEOUT=5

PASS_COUNT=0
FAIL_COUNT=0
FAILED_ITEMS=()

usage() {
  sed -n '2,14p' "$0"
  exit 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --version) EXPECTED_VERSION="$2"; shift 2 ;;
    --skip-public) SKIP_PUBLIC=1; shift ;;
    --skip-services) SKIP_SERVICES=1; shift ;;
    --json) JSON=1; shift ;;
    --timeout) TIMEOUT="$2"; shift 2 ;;
    -h|--help) usage ;;
    *) echo "未知参数：$1" >&2; usage ;;
  esac
done

pass() {
  PASS_COUNT=$((PASS_COUNT + 1))
  [ "$JSON" = "1" ] || echo "[PASS] $*"
}

fail() {
  FAIL_COUNT=$((FAIL_COUNT + 1))
  FAILED_ITEMS+=("$*")
  [ "$JSON" = "1" ] || echo "[FAIL] $*" >&2
}

# 从 health JSON 中提取字段（简单解析，字段值为字符串）
json_field() {
  local body="$1" key="$2"
  printf '%s' "$body" | sed -n "s/.*\"${key}\"[[:space:]]*:[[:space:]]*\"\([^\"]*\)\".*/\1/p" | head -n 1
}

# 从 VERSION 文件读取某 key
version_file_get() {
  local key="$1"
  [ -f "$VERSION_FILE" ] || return 0
  grep -E "^${key}=" "$VERSION_FILE" | tail -n 1 | cut -d= -f2- | tr -d '\r' || true
}

LOCAL_HEALTH_BODY=""
PUBLIC_HEALTH_BODY=""
LOCAL_VERSION=""
PUBLIC_VERSION=""

check_services() {
  local svc state
  for svc in $SERVICES; do
    state=$(systemctl is-active "$svc" 2>/dev/null || true)
    if [ "$state" = "active" ]; then
      pass "服务 $svc 运行中（active）"
    else
      fail "服务 $svc 状态异常（${state:-unknown}）"
    fi
  done
}

# 请求健康检查接口并校验：HTTP 200、status=ok、version 期望值
# 用法：check_health <名称> <基础URL> <是否校验版本 0/1>
check_health() {
  local name="$1" base="$2" check_version="$3"
  local url="$base/app-api/ome/health"
  local resp http body status version msg

  if ! resp=$(curl -sS -m "$TIMEOUT" -w '\n%{http_code}' -H 'tenant-id: 1' "$url" 2>&1); then
    fail "$name 健康检查请求失败：$url（$resp）"
    return 1
  fi
  http=$(printf '%s' "$resp" | tail -n 1)
  body=$(printf '%s' "$resp" | sed '$d')

  if [ "$http" != "200" ]; then
    fail "$name 健康检查 HTTP 状态异常：$http（$url）"
    return 1
  fi

  status=$(json_field "$body" status)
  version=$(json_field "$body" version)

  if [ "$status" != "ok" ]; then
    fail "$name 健康检查 status 非 ok：status=${status:-空} body=$body"
    return 1
  fi
  if [ -z "$version" ]; then
    fail "$name 健康检查缺少 version 字段：body=$body"
    return 1
  fi
  pass "$name 健康检查通过：version=$version"

  if [ "$name" = "本机" ]; then
    LOCAL_HEALTH_BODY="$body"; LOCAL_VERSION="$version"
  elif [ "$name" = "公网" ]; then
    PUBLIC_HEALTH_BODY="$body"; PUBLIC_VERSION="$version"
  fi

  if [ "$check_version" = "1" ] && [ -n "$EXPECTED_VERSION" ]; then
    if [ "$version" = "$EXPECTED_VERSION" ]; then
      pass "$name 版本匹配期望值：$version"
    else
      fail "$name 版本不匹配：线上=${version}，期望=${EXPECTED_VERSION}"
    fi
  fi
  return 0
}

check_admin_page() {
  local url="$PUBLIC_BASE_URL/ome-admin/index.html"
  local http
  http=$(curl -s -m "$TIMEOUT" -o /dev/null -w '%{http_code}' "$url" || true)
  if [ "$http" = "200" ]; then
    pass "运营后台页面可访问（HTTP 200）：$url"
  else
    fail "运营后台页面访问异常（HTTP ${http:-000}）：$url"
  fi
}

# 未显式传 --version 时，尝试读取服务器当前生效版本文件
if [ -z "$EXPECTED_VERSION" ]; then
  file_version=$(version_file_get version)
  if [ -n "$file_version" ]; then
    EXPECTED_VERSION="$file_version"
  fi
fi

[ "$SKIP_SERVICES" = "1" ] || check_services
check_health "本机" "$LOCAL_BASE_URL" 1
if [ "$SKIP_PUBLIC" != "1" ]; then
  check_health "公网" "$PUBLIC_BASE_URL" 1
  check_admin_page
fi

# 本机与公网版本一致性
if [ -n "$LOCAL_VERSION" ] && [ -n "$PUBLIC_VERSION" ]; then
  if [ "$LOCAL_VERSION" = "$PUBLIC_VERSION" ]; then
    pass "本机与公网版本一致：$LOCAL_VERSION"
  else
    fail "本机与公网版本不一致：本机=${LOCAL_VERSION}，公网=${PUBLIC_VERSION}"
  fi
fi

if [ "$JSON" = "1" ]; then
  failed_json=''
  for item in "${FAILED_ITEMS[@]:-}"; do
    [ -n "$item" ] || continue
    item=${item//\\/\\\\}
    item=${item//\"/\\\"}
    failed_json="${failed_json}${failed_json:+,}\"${item}\""
  done
  printf '{"passed":%d,"failed":%d,"expectedVersion":"%s","localVersion":"%s","publicVersion":"%s","failedItems":[%s]}\n' \
    "$PASS_COUNT" "$FAIL_COUNT" "${EXPECTED_VERSION}" "${LOCAL_VERSION}" "${PUBLIC_VERSION}" "$failed_json"
else
  echo "==== 健康检查结果：通过 ${PASS_COUNT} 项，失败 ${FAIL_COUNT} 项；期望版本：${EXPECTED_VERSION:-未指定} ===="
fi

if [ "$FAIL_COUNT" -gt 0 ]; then
  exit 1
fi
exit 0
