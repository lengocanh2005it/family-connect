#!/usr/bin/env bash
# Release-day check (W4-B4): API compatibility and the security suites.
#
# Usage, from api/:
#   bun run release:check <previous-release>
#
# <previous-release> is either
#   - a path to an OpenAPI JSON file of the previous release, or
#   - a git tag or ref (for example v0.9.0); its spec is exported from the
#     source at that ref, with the exporter from this checkout.
#
# Needs: oasdiff on PATH, and DATABASE_URL pointing at a migrated PostgreSQL
# database that may be wiped (the e2e suites truncate every table).
# Docs: docs/testing/security-checklist.md, "Release day".
set -uo pipefail

if [[ $# -ne 1 ]]; then
  echo "usage: bun run release:check <previous-release-tag-or-spec.json>" >&2
  exit 2
fi
base_arg=$1
api_dir=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# Suites that prove Section 12.2 (see docs/testing/security-checklist.md).
# security-checklist-doc fails when the table names a suite missing here.
security_suites=(
  route-security security-checklist security-checklist-doc auth auth-openapi
  app-version family family-locations-membership chat chat-direct chat-realtime realtime realtime-rooms
  notifications
)

results=()
failed=0
record() { # <name> <exit code>
  if [[ $2 -eq 0 ]]; then results+=("PASS  $1"); else
    results+=("FAIL  $1"); failed=1; fi
}

command -v oasdiff >/dev/null || { echo "oasdiff is not on PATH" >&2; exit 2; }
: "${DATABASE_URL:?set DATABASE_URL to a disposable, migrated database}"

echo "==> Exporting the current OpenAPI spec"
(cd "$api_dir" && bun scripts/export-openapi.ts "$work/head.json")
record "export current spec" $?

if [[ -f $base_arg ]]; then
  cp "$base_arg" "$work/base.json"
  record "previous spec: $base_arg" 0
else
  echo "==> Exporting the spec of $base_arg"
  repo=$(git -C "$api_dir" rev-parse --show-toplevel)
  (
    set -e
    git -C "$repo" archive "$base_arg" api | tar -x -C "$work"
    mkdir -p "$work/api/scripts"
    cp "$api_dir/scripts/export-openapi.ts" "$work/api/scripts/"
    cd "$work/api"
    bun install --frozen-lockfile >/dev/null
    bun scripts/export-openapi.ts "$work/base.json"
  )
  record "export spec of $base_arg" $?
fi

echo "==> oasdiff breaking (paths under /v1)"
if [[ -f $work/base.json && -f $work/head.json ]]; then
  oasdiff breaking "$work/base.json" "$work/head.json" \
    --match-path '^/v1/' --fail-on ERR
  record "oasdiff breaking: no ERR on /v1" $?
else
  record "oasdiff breaking: spec missing" 1
fi

echo "==> Security e2e suites"
# Jest silently skips a pattern that matches no file, so a renamed or deleted
# suite would drop out of the check. Every listed suite must exist.
missing=()
for suite in "${security_suites[@]}"; do
  [[ -f $api_dir/test/$suite.e2e-spec.ts ]] || missing+=("$suite")
done
if [[ ${#missing[@]} -gt 0 ]]; then
  echo "missing suites: ${missing[*]}" >&2
  record "security e2e suites: missing ${missing[*]}" 1
else
  (cd "$api_dir" && bun run test:e2e -- "${security_suites[@]/%/.e2e-spec.ts}")
  record "security e2e suites (${#security_suites[@]})" $?
fi

echo
echo "Release check summary"
printf '  %s\n' "${results[@]}"
exit $failed
