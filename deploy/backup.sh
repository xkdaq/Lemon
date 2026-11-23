#!/usr/bin/env bash
# 备份数据库和上传文件，默认保留 14 天。
# 用法（在 deploy/ 目录下执行）：
#   ./backup.sh            只有一个品牌、用 deploy/.env 部署时，备份到 backups/
#   ./backup.sh kaogong    多品牌部署（deploy/brands/kaogong.env），备份到 backups/kaogong/
# 定时：crontab -e 每个品牌加一行   30 3 * * * cd /opt/lemon/deploy && ./backup.sh kaogong >> backups/backup.log 2>&1
# 建议再把 backups/ 同步到对象存储（如 ossutil / coscmd），防止整机故障。
set -euo pipefail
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

# 数据库：--single-transaction 不锁表；密码通过容器内的 MYSQL_PWD 传入，不出现在命令行参数里
compose exec -T mysql sh -c \
  'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --routines --triggers --set-gtid-purged=OFF lemon' \
  | gzip > "${DIR}/db-${TS}.sql.gz"

# 上传的图片
compose exec -T web tar -C /data -czf - uploads > "${DIR}/uploads-${TS}.tar.gz"

# 清理过期备份
find "$DIR" -maxdepth 1 -name 'db-*.sql.gz' -mtime +"${KEEP_DAYS}" -delete
find "$DIR" -maxdepth 1 -name 'uploads-*.tar.gz' -mtime +"${KEEP_DAYS}" -delete

echo "[$(date '+%F %T')] 备份完成${BRAND_CODE:+（${BRAND_CODE}）}：db-${TS}.sql.gz $(du -h "${DIR}/db-${TS}.sql.gz" | cut -f1)，uploads-${TS}.tar.gz $(du -h "${DIR}/uploads-${TS}.tar.gz" | cut -f1)"
