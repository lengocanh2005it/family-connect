#!/usr/bin/env bash
# Nightly backup of both databases and both private Blob containers to a backup dir.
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
  env_file=".env"
  [ "$stack" = sandbox ] && env_file=".env.sandbox"
  set -a
  # shellcheck disable=SC1090
  . "$env_file"
  set +a
  staging="$BACKUP_DIR/blob-$stack-$STAMP"
  archive="$BACKUP_DIR/fc-media-$stack-$STAMP.tar.gz"
  mkdir -p "$staging"
  docker run --rm --network host \
    -e "AZURE_STORAGE_ACCOUNT_NAME=$AZURE_STORAGE_ACCOUNT_NAME" \
    -e "AZURE_STORAGE_CONTAINER_NAME=$AZURE_STORAGE_CONTAINER_NAME" \
    -e BLOB_BACKUP_DIR=/backup \
    -v "$staging:/backup" "$API_IMAGE" \
    node scripts/backup-blob-media.mjs
  tar czf "$archive.partial" -C "$staging" .
  mv "$archive.partial" "$archive"
  rm -rf "$staging"
done

find "$BACKUP_DIR" -maxdepth 1 -type f -name 'fc-*.gz' -mtime +"$KEEP_DAYS" -delete
ls -lh "$BACKUP_DIR" | tail -n 5
