#!/usr/bin/env bash
#
# FeiTwnd 服务监控脚本
#
# 检查项:
#   1. 后端 /health 是否返回 200
#   2. 四个前端站点 HTTP 状态码是否正常
#   3. 磁盘使用率是否达到阈值（默认 85%）
#   4. SSL 证书剩余天数（仅当配置了 SSL_DOMAINS 时检查，依赖 openssl）
#
# 输出约定:
#   默认只输出异常项，全部正常时静默退出，便于 cron 仅在异常时发邮件/告警；
#   设置 VERBOSE=1 输出全部检查结果；存在任一异常时退出码为 1。
#
# 用法:
#   bash docker/monitor.sh
#   VERBOSE=1 bash docker/monitor.sh
#   SITE_URLS="https://feitwnd.cc https://blog.feitwnd.cc" DISK_THRESHOLD=90 bash docker/monitor.sh
#   SSL_DOMAINS="feitwnd.cc blog.feitwnd.cc cv.feitwnd.cc admin.feitwnd.cc" bash docker/monitor.sh
#
# 可覆盖的环境变量:
#   BACKEND_HEALTH_URL  后端健康检查地址，默认 http://127.0.0.1:5922/health
#   SITE_URLS           站点列表（空格分隔），默认四个正式域名
#   DISK_PATH           磁盘检查挂载点，默认 /
#   DISK_THRESHOLD      磁盘使用率告警阈值（百分比整数），默认 85
#   SSL_DOMAINS         SSL 检查域名列表（空格分隔），默认空表示不检查
#   SSL_PORT            证书端口，默认 443
#   SSL_WARN_DAYS       证书剩余天数告警阈值，默认 14
#   CURL_TIMEOUT        curl 超时秒数，默认 10
#   VERBOSE             置 1 时输出全部检查结果
#
# cron 示例（每 5 分钟检查一次；有异常时 stdout 会触发 MAILTO 邮件）:
#   */5 * * * * cd /opt/FeiTwnd && /bin/bash docker/monitor.sh
#
set -uo pipefail

# 异常计数与输出函数。全部使用 return 0，避免调用处受非零返回值影响
problems=0

report_ok() {
  if [ "${VERBOSE:-0}" = "1" ]; then
    echo "[正常] $*"
  fi
  return 0
}

report_fail() {
  echo "[异常] $*"
  problems=$((problems + 1))
  return 0
}

# 检查后端健康接口
check_backend() {
  local url="${BACKEND_HEALTH_URL:-http://127.0.0.1:5922/health}"
  local code
  # curl 连接失败时仍会经 -w 输出 000，故用 || 覆盖为单个 000，避免拼成 000000
  code="$(curl -s -o /dev/null -m "${CURL_TIMEOUT:-10}" -w '%{http_code}' "$url" 2>/dev/null)" || code="000"
  if [ "$code" = "200" ]; then
    report_ok "后端健康检查 $url -> $code"
  else
    report_fail "后端健康检查 $url -> $code（期望 200，请检查 feitwnd-backend 容器与 5922 端口）"
  fi
}

# 检查四个前端站点（-L 跟随跳转，最终状态码应为 2xx）
check_sites() {
  local url code
  for url in ${SITE_URLS:-https://feitwnd.cc https://blog.feitwnd.cc https://cv.feitwnd.cc https://admin.feitwnd.cc}; do
    code="$(curl -s -L -o /dev/null -m "${CURL_TIMEOUT:-10}" -w '%{http_code}' "$url" 2>/dev/null)" || code="000"
    case "$code" in
      200|301|302|308)
        report_ok "站点 $url -> $code"
        ;;
      *)
        report_fail "站点 $url -> $code（期望 2xx/3xx，请检查 Nginx 与静态文件目录）"
        ;;
    esac
  done
}

# 检查磁盘使用率
check_disk() {
  local path="${DISK_PATH:-/}" threshold="${DISK_THRESHOLD:-85}" usage
  usage="$(df -P "$path" 2>/dev/null | awk 'NR==2 {gsub(/%/, "", $5); print $5}')"
  if [ -z "$usage" ]; then
    report_fail "磁盘检查失败: 无法读取挂载点 $path 的使用率"
    return 0
  fi
  if [ "$usage" -ge "$threshold" ]; then
    report_fail "磁盘使用率 ${usage}% 已达阈值 ${threshold}%（挂载点 $path），请清理日志或备份"
  else
    report_ok "磁盘使用率 ${usage}%（挂载点 $path，阈值 ${threshold}%）"
  fi
}

# 检查 SSL 证书剩余天数（未配置 SSL_DOMAINS 时跳过）
check_ssl() {
  local domain expiry epoch now days
  if [ -z "${SSL_DOMAINS:-}" ]; then
    report_ok "未配置 SSL_DOMAINS，跳过 SSL 证书检查"
    return 0
  fi
  if ! command -v openssl >/dev/null 2>&1; then
    report_fail "未找到 openssl 命令，无法检查 SSL 证书"
    return 0
  fi
  for domain in $SSL_DOMAINS; do
    expiry="$(echo | openssl s_client -servername "$domain" -connect "$domain:${SSL_PORT:-443}" 2>/dev/null \
      | openssl x509 -noout -enddate 2>/dev/null | cut -d= -f2)"
    if [ -z "$expiry" ]; then
      report_fail "SSL 证书检查失败: $domain:${SSL_PORT:-443} 无法获取证书（域名解析或端口不通？）"
      continue
    fi
    epoch="$(date -d "$expiry" +%s 2>/dev/null || true)"
    if [ -z "$epoch" ]; then
      report_fail "SSL 证书到期时间解析失败: $domain -> $expiry"
      continue
    fi
    now="$(date +%s)"
    days=$(( (epoch - now) / 86400 ))
    if [ "$days" -lt "${SSL_WARN_DAYS:-14}" ]; then
      report_fail "SSL 证书 $domain 剩余 ${days} 天（告警阈值 ${SSL_WARN_DAYS:-14} 天），请及时续期并 reload"
    else
      report_ok "SSL 证书 $domain 剩余 ${days} 天"
    fi
  done
}

command -v curl >/dev/null 2>&1 || { echo "[异常] 未找到 curl 命令，无法执行监控检查"; exit 1; }

check_backend
check_sites
check_disk
check_ssl

if [ "$problems" -gt 0 ]; then
  echo "[汇总] 共发现 $problems 项异常，检查时间: $(date '+%Y-%m-%d %H:%M:%S')"
  exit 1
fi

if [ "${VERBOSE:-0}" = "1" ]; then
  echo "[汇总] 全部检查通过，检查时间: $(date '+%Y-%m-%d %H:%M:%S')"
fi
exit 0
