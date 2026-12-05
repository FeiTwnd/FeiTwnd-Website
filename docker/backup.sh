#!/usr/bin/env bash
#
# FeiTwnd MySQL 备份脚本
#
# 作用:
#   通过 `docker compose exec -T mysql mysqldump` 导出数据库，gzip 压缩后存入 docker/backups/，
#   文件名带时间戳，并自动只保留最近 N 份（默认 7 份）。
#
# 用法:
#   bash docker/backup.sh
#   BACKUP_KEEP=14 bash docker/backup.sh
#   MYSQL_DATABASE=FeiTwnd MYSQL_USER=feitwnd MYSQL_PASSWORD=xxx bash docker/backup.sh
#
# 可覆盖的环境变量:
#   MYSQL_DATABASE   数据库名，优先取环境变量，其次 .env，最后内置 FeiTwnd
#   MYSQL_USER       数据库账号，默认 feitwnd
#   MYSQL_PASSWORD   数据库密码，默认取 .env 中的 MYSQL_PASSWORD
#   MYSQL_SERVICE    compose 服务名，默认 mysql（走 docker compose exec）
#   MYSQL_CONTAINER  容器名；设置后改用 `docker exec` 直连该容器，覆盖 MYSQL_SERVICE
#   BACKUP_DIR       备份目录，默认 docker/backups
#   BACKUP_KEEP      保留份数，默认 7
#   ENV_FILE         环境变量文件路径，默认仓库根目录 .env
#
# cron 示例（每天 03:30 备份，输出追加到日志；cron 配置了 MAILTO 时失败会发邮件）:
#   30 3 * * * cd /opt/FeiTwnd && /bin/bash docker/backup.sh >> /var/log/feitwnd-backup.log 2>&1
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(dirname "$SCRIPT_DIR")"
ENV_FILE="${ENV_FILE:-$REPO_ROOT/.env}"
COMPOSE_FILE="$REPO_ROOT/docker-compose.yml"

# 从 .env 读取单个键的值。
# 不直接 source .env: compose 的 .env 允许未加引号的值包含空格，source 会把空格之后的内容当作命令执行。
# 取值优先级: 已导出的环境变量 > .env 文件 > 内置默认值。
env_or_default() {
  local key="$1" default_value="$2" value=""
  value="$(printenv "$key" 2>/dev/null || true)"
  if [ -z "$value" ] && [ -f "$ENV_FILE" ]; then
    value="$(sed -n "s/^[[:space:]]*${key}=//p" "$ENV_FILE" | tail -n 1 | sed -e 's/^"//' -e 's/"$//' -e "s/^'//" -e "s/'$//")"
  fi
  [ -n "$value" ] || value="$default_value"
  printf '%s' "$value"
}

MYSQL_DATABASE="$(env_or_default MYSQL_DATABASE FeiTwnd)"
MYSQL_USER="$(env_or_default MYSQL_USER feitwnd)"
MYSQL_PASSWORD="$(env_or_default MYSQL_PASSWORD '')"
MYSQL_SERVICE="${MYSQL_SERVICE:-mysql}"
MYSQL_CONTAINER="${MYSQL_CONTAINER:-}"
BACKUP_DIR="${BACKUP_DIR:-$SCRIPT_DIR/backups}"
BACKUP_KEEP="${BACKUP_KEEP:-7}"

command -v docker >/dev/null 2>&1 || { echo "[错误] 未找到 docker 命令，请先安装 Docker" >&2; exit 1; }
command -v gzip >/dev/null 2>&1 || { echo "[错误] 未找到 gzip 命令，请先安装 gzip" >&2; exit 1; }
mkdir -p "$BACKUP_DIR"

timestamp="$(date +%Y%m%d_%H%M%S)"
backup_file="$BACKUP_DIR/${MYSQL_DATABASE}_${timestamp}.sql.gz"
tmp_file="$BACKUP_DIR/.${MYSQL_DATABASE}_${timestamp}.sql.gz.tmp"

# 用 MYSQL_PWD 传递密码，避免密码出现在容器内的进程参数里；-T 关闭 TTY，保证管道输出干净
run_args=(-e "MYSQL_PWD=$MYSQL_PASSWORD")
if [ -n "$MYSQL_CONTAINER" ]; then
  run=(docker exec -i "${run_args[@]}" "$MYSQL_CONTAINER")
else
  run=(docker compose -f "$COMPOSE_FILE" exec -T "${run_args[@]}" "$MYSQL_SERVICE")
fi

echo "[信息] 开始备份数据库 $MYSQL_DATABASE 到 $backup_file"

# 先写临时文件再改名: mysqldump 中途失败时不会留下被误当成正常备份的半截文件。
# --no-tablespaces 避免普通账号因缺少 PROCESS 权限而失败，--set-gtid-purged=OFF 兼容未开 GTID 的实例
if ! "${run[@]}" mysqldump \
      --single-transaction \
      --quick \
      --no-tablespaces \
      --set-gtid-purged=OFF \
      --default-character-set=utf8mb4 \
      -u"$MYSQL_USER" \
      "$MYSQL_DATABASE" | gzip -9 > "$tmp_file"; then
  rm -f "$tmp_file"
  echo "[错误] mysqldump 执行失败，请检查 MySQL 容器状态、库名与账号密码" >&2
  exit 1
fi

mv "$tmp_file" "$backup_file"
echo "[信息] 备份完成: $backup_file ($(du -h "$backup_file" | cut -f1))"

# 只保留最近 BACKUP_KEEP 份（按修改时间倒序，删除多出来的旧备份）
if compgen -G "$BACKUP_DIR/*.sql.gz" > /dev/null; then
  ls -1t "$BACKUP_DIR"/*.sql.gz | tail -n +"$((BACKUP_KEEP + 1))" | while read -r old_file; do
    rm -f "$old_file"
    echo "[信息] 清理旧备份: $old_file"
  done
fi

echo "[信息] 当前保留备份数量: $(find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.sql.gz' | wc -l)"
