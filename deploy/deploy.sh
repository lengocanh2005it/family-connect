#!/usr/bin/env bash
# Runs on the VPS from /srv/familyconnect (called by .github/workflows/deploy-staging.yml).
#   ./deploy.sh <image-tag>   pull, migrate, start the new API, wait until healthy
#   ./deploy.sh --rollback    go back to the tag that ran before the last deploy
# A rollback swaps the image only; migrations are never undone, so they must stay
# backward compatible with the previous API (expand, then contract).
set -euo pipefail
cd "$(dirname "$0")"

set_tag() {
  if grep -qE '^API_TAG=' .env; then
    sed -i.bak "s|^API_TAG=.*|API_TAG=$1|" .env && rm -f .env.bak
  else
    echo "API_TAG=$1" >> .env
  fi
}

start() {
  # --wait blocks until the API HEALTHCHECK reports healthy, or fails.
  docker compose up -d --remove-orphans --wait --wait-timeout 120 || {
    docker compose logs --tail 50 api >&2
    return 1
  }
}

if [[ "${1:-}" == --rollback ]]; then
  previous=$(cat .previous_api_tag)
  echo "Rolling back to $previous"
  set_tag "$previous"
  start
  exit 0
fi

tag="${1:?usage: deploy.sh <image-tag> | --rollback}"
current=$(grep -E '^API_TAG=' .env | cut -d= -f2- || true)
if [[ -n "$current" && "$current" != "$tag" ]]; then
  echo "$current" > .previous_api_tag
fi

set_tag "$tag"
docker compose pull --quiet
docker compose --profile migrate pull --quiet migrate
docker compose run --rm migrate
start
docker image prune -f > /dev/null
echo "Deployed $tag"
