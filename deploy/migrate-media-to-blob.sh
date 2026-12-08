#!/usr/bin/env bash
# Copy existing media-volume files to the configured private Blob container.
# Verify downloaded bytes while preserving the source volume.
set -euo pipefail

STACK="${1:-}"
case "$STACK" in
  prod) ENV_FILE=".env"; COMPOSE_FILE="docker-compose.prod.yml"; VOLUME="family-connect-prod_media" ;;
  sandbox) ENV_FILE=".env.sandbox"; COMPOSE_FILE="docker-compose.sandbox.yml"; VOLUME="family-connect-sandbox_media" ;;
  *) echo "Usage: $0 [prod|sandbox]" >&2; exit 2 ;;
esac

cd "$(dirname "$0")"
COMPOSE=(docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE")
docker volume inspect "$VOLUME" >/dev/null
"${COMPOSE[@]}" run --rm --no-deps -v "$VOLUME:/media:ro" -e MEDIA_ROOT=/media api \
  node scripts/migrate-local-media-to-blob.mjs
