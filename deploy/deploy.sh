#!/usr/bin/env bash
# Deploy one stack on the VM: pull the image, run migrations, restart.
# Usage (from anywhere on the server):
#   ./deploy.sh prod      # or: ./deploy.sh sandbox
set -euo pipefail

STACK="${1:-prod}"
case "$STACK" in
  prod)    ENV_FILE=".env";         COMPOSE_FILE="docker-compose.prod.yml" ;;
  sandbox) ENV_FILE=".env.sandbox"; COMPOSE_FILE="docker-compose.sandbox.yml" ;;
  *) echo "Usage: $0 [prod|sandbox]" >&2; exit 2 ;;
esac

cd "$(dirname "$0")"
COMPOSE=(docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE")

"${COMPOSE[@]}" --profile tools pull
"${COMPOSE[@]}" up -d --wait --wait-timeout 120 db
"${COMPOSE[@]}" run --rm --no-deps migrate
"${COMPOSE[@]}" up -d --wait --wait-timeout 180 api
"${COMPOSE[@]}" exec -T api node scripts/smoke.mjs http://localhost:3000
"${COMPOSE[@]}" ps
