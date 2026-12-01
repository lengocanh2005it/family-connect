#!/usr/bin/env bash
# Nightly backup (work plan 11.3): database dump + media archive, kept 7 days locally
# and copied to BACKUP_REMOTE (a second place) when set. Run from /srv/familyconnect:
#   15 3 * * * cd /srv/familyconnect && ./backup.sh >> backups/backup.log 2>&1
# Restore (tested once in W4-N4):
#   docker compose exec -T postgres pg_restore -U familyconnect -d familyconnect --clean --if-exists < backups/db-<stamp>.dump
#   docker compose exec -T api tar xzf - -C /app/media < backups/media-<stamp>.tgz
set -euo pipefail
cd "$(dirname "$0")"

BACKUP_REMOTE=$(grep -E '^BACKUP_REMOTE=' .env | cut -d= -f2- || true)
stamp=$(date -u +%Y%m%dT%H%M%SZ)
mkdir -p backups
chmod 700 backups

docker compose exec -T postgres pg_dump -U familyconnect -d familyconnect --format=custom \
  > "backups/db-$stamp.dump"
docker compose exec -T api tar czf - -C /app/media . > "backups/media-$stamp.tgz"

# A truncated dump still exits 0 from the shell's point of view; check it is readable.
docker compose exec -T postgres pg_restore --list < "backups/db-$stamp.dump" > /dev/null
echo "$(date -u +%FT%TZ) backup $stamp: $(du -h "backups/db-$stamp.dump" | cut -f1) db, $(du -h "backups/media-$stamp.tgz" | cut -f1) media"

find backups -name 'db-*.dump' -mtime +7 -delete
find backups -name 'media-*.tgz' -mtime +7 -delete

if [[ -n "$BACKUP_REMOTE" ]]; then
  rsync -a --include='db-*.dump' --include='media-*.tgz' --exclude='*' backups/ "$BACKUP_REMOTE/"
  echo "$(date -u +%FT%TZ) copied to $BACKUP_REMOTE"
else
  echo "WARNING: BACKUP_REMOTE is empty; a backup on the same VPS is not a backup" >&2
fi
