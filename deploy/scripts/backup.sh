#!/usr/bin/env bash
# 每日自动备份脚本（建议添加到 crontab：0 3 * * * /path/to/JobInsight/deploy/scripts/backup.sh）
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
BACKUP_DIR="${BACKUP_DIR:-$ROOT_DIR/backups}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
STAMP="$(date +%Y%m%d_%H%M%S)"

if [ -f "$ROOT_DIR/.env" ]; then
  set -a
  source "$ROOT_DIR/.env"
  set +a
fi

mkdir -p "$BACKUP_DIR"

echo "[1/3] 备份 MySQL 数据库 (${MYSQL_DATABASE:-jobinsight})..."
docker exec jobinsight-mysql mysqldump \
  -u"${MYSQL_USER:-jobinsight}" \
  -p"${MYSQL_PASSWORD}" \
  --single-transaction --routines --triggers \
  "${MYSQL_DATABASE:-jobinsight}" | gzip > "$BACKUP_DIR/mysql_${STAMP}.sql.gz"

echo "[2/3] 备份上传静态文件 (data/music, data/community)..."
tar -czf "$BACKUP_DIR/data_${STAMP}.tar.gz" -C "$ROOT_DIR" data/music data/community 2>/dev/null || true

echo "[3/3] 清理超过 ${RETENTION_DAYS} 天的历史备份..."
find "$BACKUP_DIR" -type f -name "*.gz" -mtime +"$RETENTION_DAYS" -delete

echo "备份完成：$BACKUP_DIR"
