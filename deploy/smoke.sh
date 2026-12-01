#!/usr/bin/env bash
# Smoke check after each deploy (work plan 11.3): /health, register, login, /docs locked.
# Usage: deploy/smoke.sh https://<domain>
# Each run registers one throwaway profile (smoke-<time>-<random>@example.com).
# Set SMOKE_CURL_OPTS=-k only for a local test against Caddy's internal CA.
set -euo pipefail

base="${1:?usage: smoke.sh https://<domain>}"
base="${base%/}"
tmp=$(mktemp); trap 'rm -f "$tmp"' EXIT
read -r -a extra <<< "${SMOKE_CURL_OPTS:-}"
curl_json() {
  curl -sS ${extra[@]+"${extra[@]}"} --max-time 15 -o "$tmp" -w '%{http_code}' \
    -H 'Content-Type: application/json' \
    -H 'X-Client-Platform: android' -H 'X-Client-Version: 999.0.0' "$@"
}
fail() { echo "SMOKE FAIL: $*" >&2; cat "$tmp" >&2 2>/dev/null || true; exit 1; }

code=$(curl_json "$base/health")
{ [[ "$code" == 200 ]] && grep -q '"ok"' "$tmp"; } || fail "/health returned $code"
echo "ok   /health"

code=$(curl -sS ${extra[@]+"${extra[@]}"} --max-time 15 -o /dev/null -w '%{http_code}' "$base/docs")
[[ "$code" == 401 ]] || fail "/docs returned $code without credentials, expected 401"
echo "ok   /docs needs basic auth"

email="smoke-$(date +%s)-$RANDOM@example.com"
password="smoke-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
body=$(printf '{"email":"%s","password":"%s","displayName":"Smoke Test"}' "$email" "$password")
code=$(curl_json -X POST --data "$body" "$base/v1/auth/register")
[[ "$code" == 201 ]] || fail "register returned $code"
echo "ok   POST /v1/auth/register"

body=$(printf '{"email":"%s","password":"%s"}' "$email" "$password")
code=$(curl_json -X POST --data "$body" "$base/v1/auth/login")
{ [[ "$code" == 200 ]] && grep -q '"accessToken"' "$tmp"; } || fail "login returned $code"
echo "ok   POST /v1/auth/login"
