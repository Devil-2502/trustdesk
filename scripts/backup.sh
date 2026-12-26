#!/usr/bin/env bash
# Sao lưu database và file upload của TrustDesk trên máy chủ. Giữ 7 bản gần nhất.
# Chạy mỗi đêm bằng cron:  15 2 * * *  cd /opt/trustdesk && bash scripts/backup.sh >> backups/backup.log 2>&1
set -euo pipefail
cd "$(dirname "$0")/.."

COMPOSE="docker compose -f docker-compose.prod.yml"
STAMP=$(date +%Y%m%d-%H%M%S)
mkdir -p backups

# --single-transaction: bản sao nhất quán mà không khoá bảng, ứng dụng vẫn chạy bình thường
$COMPOSE exec -T mysql sh -c 'mysqldump --single-transaction --routines --no-tablespaces -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"' \
  | gzip > "backups/db-$STAMP.sql.gz"
$COMPOSE exec -T api tar -czf - -C /data uploads > "backups/uploads-$STAMP.tar.gz"

ls -1t backups/db-*.sql.gz | tail -n +8 | xargs -r rm --
ls -1t backups/uploads-*.tar.gz | tail -n +8 | xargs -r rm --
echo "$(date -Is) backup $STAMP done"
