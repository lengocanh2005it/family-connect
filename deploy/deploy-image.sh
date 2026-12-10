#!/usr/bin/env bash
# Deploy a specific API_IMAGE tag to one stack: pull, migrate, restart, smoke-check.
# Usage: ./deploy-image.sh <prod|sandbox> <full-sha>
# The image tag format is sha-<full-commit-sha> (see .github/workflows/api-image.yml).
set -euo pipefail

STACK="${1:-}"
SHA="${2:-}"
case "$STACK" in
  prod)    ENV_FILE=".env";         COMPOSE_FILE="docker-compose.prod.yml" ;;
  sandbox) ENV_FILE=".env.sandbox"; COMPOSE_FILE="docker-compose.sandbox.yml" ;;
  *) echo "Usage: $0 <prod|sandbox> <full-sha>" >&2; exit 2 ;;
esac
if [ -z "$SHA" ]; then
  echo "Usage: $0 <prod|sandbox> <full-sha>" >&2
  exit 2
fi

cd "$(dirname "$0")"
IMAGE_BASE="ghcr.io/lengocanh2005it/family-connect-api"
if grep -q "^API_IMAGE=" "$ENV_FILE"; then
  IMAGE_BASE="$(grep "^API_IMAGE=" "$ENV_FILE" | tail -n 1 | cut -d= -f2- | sed 's/:.*//')"
fi
API_IMAGE="${IMAGE_BASE}:sha-${SHA}"

# shellcheck disable=SC1090
set -a; . "./$ENV_FILE"; set +a
export API_IMAGE

COMPOSE=(docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE")
"${COMPOSE[@]}" --profile tools pull
"${COMPOSE[@]}" up -d --wait --wait-timeout 120 db
"${COMPOSE[@]}" run --rm --no-deps migrate
"${COMPOSE[@]}" up -d --wait --wait-timeout 180 api
"${COMPOSE[@]}" exec -T api node scripts/smoke.mjs http://localhost:3000
"${COMPOSE[@]}" ps
