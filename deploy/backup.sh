#!/usr/bin/env bash
# Nightly backup of both databases and both media volumes to a backup dir.
# Cron (on the VM): 15 2 * * * /home/deploy/family-connect/deploy/backup.sh >> /var/log/fc-backup.log 2>&1
# Then copy BACKUP_DIR to another place (a member's machine or object storage):
#   a backup on the same VM is not a backup.
set -euo pipefail
umask 077

cd "$(dirname "$0")"
BACKUP_DIR="${BACKUP_DIR:-/home/deploy/backups}"
KEEP_DAYS="${KEEP_DAYS:-14}"
STAMP="$(date +%Y%m%d-%H%M%S)"
mkdir -p "$BACKUP_DIR"

dump() { # stack compose-file env-file
  local compose=(docker compose --env-file "$3" -f "$2")
  "${compose[@]}" exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB"' \
    | gzip > "$BACKUP_DIR/fc-$1-$STAMP.sql.gz.partial"
  mv "$BACKUP_DIR/fc-$1-$STAMP.sql.gz.partial" "$BACKUP_DIR/fc-$1-$STAMP.sql.gz"
}

dump prod    docker-compose.prod.yml    .env
dump sandbox docker-compose.sandbox.yml .env.sandbox

for stack in prod sandbox; do
  docker run --rm --user "$(id -u):$(id -g)" -v "family-connect-$stack"_media:/media:ro -v "${BACKUP_DIR}:/backup" alpine:3.22 \
    tar czf "/backup/fc-media-$stack-$STAMP.tar.gz.partial" -C /media .
  mv "$BACKUP_DIR/fc-media-$stack-$STAMP.tar.gz.partial" "$BACKUP_DIR/fc-media-$stack-$STAMP.tar.gz"
done

find "$BACKUP_DIR" -maxdepth 1 -type f -name 'fc-*.gz' -mtime +"$KEEP_DAYS" -delete
ls -lh "$BACKUP_DIR" | tail -n 5
