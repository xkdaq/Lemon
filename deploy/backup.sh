#!/usr/bin/env bash
# 备份数据库和上传文件，默认保留 14 天。
# 用法（在 deploy/ 目录下执行）：
#   ./backup.sh            只有一个品牌、用 deploy/.env 部署时，备份到 backups/
#   ./backup.sh kaogong    多品牌部署（deploy/brands/kaogong.env），备份到 backups/kaogong/
# 定时（每个品牌一行，写在 /etc/cron.d/lemon-backup，不放 root 的 crontab，免得宝塔改计划任务时被覆盖）：
#   30 3 * * * root cd /opt/lemon/deploy && ./backup.sh >> backups/backup.log 2>&1
#
# - 数据库每次都备份；先写临时文件，校验完整（gzip 能解开、结尾有 "Dump completed"）才改成正式文件名
# - 上传的图片只在有变化时才重新打包（按文件名 + 大小 + 修改时间判断），最新的一份不会被清理
# - 失败时往后台「系统参数」里配置的飞书群机器人（notify.feishu_webhook）发一条提醒
# - 配了异地（deploy/backup.env 里的 OSS_BUCKET，加 deploy/ossutil.cfg 和 ossutil 命令）就再传一份到阿里云 OSS：
#     <前缀>/db/db-时间.sql.gz        每次都传；过期靠 Bucket 的生命周期规则删（建议 <前缀>/db/ 30 天）
#     <前缀>/uploads/uploads-时间.tar.gz  OSS 上没有最新这份时才传，只留最新 3 份
#   前缀默认 lemon（多品牌时是品牌代号），可在 backup.env 里用 OSS_PREFIX 改。异地传失败不影响本地备份，只发飞书提醒
# 没配异地时备份只在本机，和数据库在同一块盘上，整机或磁盘故障时会一起丢。
set -Eeuo pipefail
cd "$(dirname "$0")"

KEEP_DAYS="${KEEP_DAYS:-14}"
TS="$(date +%Y%m%d-%H%M%S)"
BRAND_CODE="${1:-}"
if [[ -n "$BRAND_CODE" ]]; then
  DIR="backups/${BRAND_CODE}"
  compose() { ./compose.sh "$BRAND_CODE" "$@"; }
else
  DIR="backups"
  compose() { docker compose "$@"; }
fi
mkdir -p "$DIR"
DB_FILE="${DIR}/db-${TS}.sql.gz"
UP_FILE="${DIR}/uploads-${TS}.tar.gz"
OSS_CFG="ossutil.cfg"
OSS_BUCKET=""
# shellcheck disable=SC1091
[[ -f backup.env ]] && . ./backup.env
OSS_PREFIX="${OSS_PREFIX:-${BRAND_CODE:-lemon}}"

log() { echo "[$(date '+%F %T')] $*"; }

# 在 MySQL 容器里执行一条 SQL，只输出结果；密码通过容器内的 MYSQL_PWD 传入，不出现在命令行参数里
mysql_q() {
  compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N -B lemon -e "$0"' "$1"
}

# 发飞书提醒；没配 webhook 或数据库连不上就算了（不影响退出码）
alert() {
  local text="$1" hook secret ts sign extra=""
  hook="$(mysql_q "SELECT config_value FROM sys_config WHERE config_key = 'notify.feishu_webhook'" 2>/dev/null)" || return 0
  [[ -n "$hook" ]] || return 0
  secret="$(mysql_q "SELECT config_value FROM sys_config WHERE config_key = 'notify.feishu_secret'" 2>/dev/null)" || secret=""
  if [[ -n "$secret" ]]; then
    ts="$(date +%s)"
    sign="$(openssl dgst -sha256 -hmac "$(printf '%s\n%s' "$ts" "$secret")" -binary </dev/null | base64)"
    extra="\"timestamp\":\"${ts}\",\"sign\":\"${sign}\","
  fi
  text="${text//\\/\\\\}"
  text="${text//\"/\\\"}"
  curl -sS -m 10 -H 'Content-Type: application/json; charset=utf-8' \
    -d "{${extra}\"msg_type\":\"text\",\"content\":{\"text\":\"${text}\"}}" "$hook" >/dev/null 2>&1 || true
}

oss() {
  ossutil "$@" --config-file "$OSS_CFG"
}

# 传一份到 OSS；任何一步失败就返回非零，由调用处发提醒（不中断备份）
offsite() {
  local base="oss://${OSS_BUCKET}/${OSS_PREFIX}" up_name old
  command -v ossutil >/dev/null || { echo "找不到 ossutil 命令"; return 1; }
  [[ -f "$OSS_CFG" ]] || { echo "缺少 $(pwd)/${OSS_CFG}"; return 1; }
  # 模板里的 AccessKey 还没换成真的：当作还没配好，不报警（返回 2）
  if grep -q '这里换成' "$OSS_CFG"; then echo "${OSS_CFG} 里的 AccessKey 还没填"; return 2; fi
  oss cp -f "$DB_FILE" "${base}/db/$(basename "$DB_FILE")" >/dev/null || { echo "数据库备份上传失败"; return 1; }
  up_name="$(basename "$latest_up")"
  if ! oss stat "${base}/uploads/${up_name}" >/dev/null 2>&1; then
    oss cp -f "$latest_up" "${base}/uploads/${up_name}" >/dev/null || { echo "图片打包上传失败"; return 1; }
    # 只留最新 3 份（文件名带时间，按名字排序就是按时间）
    oss ls "${base}/uploads/" --short-format 2>/dev/null | grep -o 'oss://.*uploads-[0-9-]*\.tar\.gz' | sort | head -n -3 |
      while read -r old; do oss rm -f "$old" >/dev/null || true; done
    echo "已传 db、uploads"
  else
    echo "已传 db（图片 OSS 上已有最新一份）"
  fi
}

on_fail() {
  local line="$1"
  trap - ERR
  rm -f "${DB_FILE}.tmp" "${UP_FILE}.tmp"
  log "备份失败（backup.sh 第 ${line} 行）"
  alert "【数据库自动备份失败】$(hostname)${BRAND_CODE:+ 品牌 ${BRAND_CODE}}，backup.sh 第 ${line} 行出错，详情看服务器 $(pwd)/${DIR}/backup.log（或 backups/backup.log）"
  exit 1
}
trap 'on_fail $LINENO' ERR

# 同一时间只跑一个：部署前的备份（ship.py 发后端时会先跑本脚本）和定时备份撞上时，后来的等前一个跑完再备份，
# 最多等 15 分钟，等不到就按失败处理（发后端会因此中止，不会在没有新备份的情况下切换）
exec 9>"${DIR}/.backup.lock"
flock -w 900 9

# 数据库：--single-transaction 不锁表
compose exec -T mysql sh -c \
  'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --routines --triggers --set-gtid-purged=OFF lemon' \
  | gzip > "${DB_FILE}.tmp"
gzip -t "${DB_FILE}.tmp"
gunzip -c "${DB_FILE}.tmp" | tail -n 1 | grep -q 'Dump completed'
mv "${DB_FILE}.tmp" "$DB_FILE"
summary="db-${TS}.sql.gz $(du -h "$DB_FILE" | cut -f1)"

# 上传的图片：和上次打包时比，没变化就不再打一份
manifest="$(compose exec -T web sh -c 'cd /data && find uploads -type f -exec stat -c "%n %s %Y" {} + | sort' | md5sum | cut -d' ' -f1)"
latest_up="$(ls -1t "${DIR}"/uploads-*.tar.gz 2>/dev/null | head -n 1 || true)"
if [[ -n "$latest_up" && -f "${DIR}/.uploads.md5" && "$(cat "${DIR}/.uploads.md5")" == "$manifest" ]]; then
  summary="${summary}，图片没有变化（最新一份是 $(basename "$latest_up")）"
else
  compose exec -T web tar -C /data -czf - uploads > "${UP_FILE}.tmp"
  gzip -t "${UP_FILE}.tmp"
  mv "${UP_FILE}.tmp" "$UP_FILE"
  echo "$manifest" > "${DIR}/.uploads.md5"
  latest_up="$UP_FILE"
  summary="${summary}，uploads-${TS}.tar.gz $(du -h "$UP_FILE" | cut -f1)"
fi

# 清理过期备份（图片的最新一份始终保留）
find "$DIR" -maxdepth 1 -name 'db-*.sql.gz' -mtime +"${KEEP_DAYS}" -delete
find "$DIR" -maxdepth 1 -name 'uploads-*.tar.gz' -mtime +"${KEEP_DAYS}" ! -path "$latest_up" -delete

# 异地：OSS（没配就跳过）
if [[ -n "$OSS_BUCKET" ]]; then
  if result="$(offsite 2>&1)"; then
    summary="${summary}；异地 oss://${OSS_BUCKET}/${OSS_PREFIX}/ ${result}"
  elif [[ $? -eq 2 ]]; then
    summary="${summary}；异地还没配好：${result}"
  else
    summary="${summary}；异地失败：${result//$'\n'/ }"
    alert "【备份异地上传失败】$(hostname)${BRAND_CODE:+ 品牌 ${BRAND_CODE}}：${result//$'\n'/ }。本机这份备份是好的（$(basename "$DB_FILE")），详情看服务器 $(pwd)/${DIR}/backup.log"
  fi
else
  summary="${summary}；没配异地"
fi

log "备份完成${BRAND_CODE:+（${BRAND_CODE}）}：${summary}"
