# Staging deploy

One VPS runs Caddy, the API and Postgres with Docker Compose (work plan Section 11,
task `W2-N6`, issue #25).

```
phone --HTTPS / WSS (443)--> caddy (Let's Encrypt) --> api:3000 --> postgres
                                                      volumes: pgdata, media
```

| File | On the server | Purpose |
|---|---|---|
| `docker-compose.staging.yml` | `/srv/familyconnect/docker-compose.yml` | Caddy, API, one-off `migrate` job, Postgres. Only Caddy publishes ports. |
| `Caddyfile` | `/srv/familyconnect/Caddyfile` | Automatic HTTPS, WebSocket pass-through, basic auth on `/docs`. |
| `.env.example` | `/srv/familyconnect/.env` (mode 600) | The only place secrets live. |
| `backup.sh` | `/srv/familyconnect/backup.sh` | Nightly `pg_dump` + media archive, copied to a second place. |
| `smoke.sh` | run from anywhere | `/health`, `/docs` locked, register, login. |
| `deploy.sh` | `/srv/familyconnect/deploy.sh` | Pull, migrate, start, wait for healthy; `--rollback` returns to the previous image. |

## Images

`api/Dockerfile` builds two targets from one build:

- `runtime` (default): compiled API and production `node_modules`, runs as the `node`
  user, with a Docker `HEALTHCHECK` on `/health`.
- `migrate`: runs `prisma migrate deploy` and exits.

**Why migrations are a separate step, not part of API start-up.** The runtime image
carries no Prisma CLI or schema engine. A failed migration stops the deploy while the old
API is still serving, instead of leaving a crash-looping container. And if the API is ever
scaled or restarted in a loop, it does not race itself on DDL. The deploy runs
`docker compose run --rm migrate` before `docker compose up -d`. Migrations must stay
backward compatible with the running API (expand, then contract), because a rollback
only swaps the image and never undoes a migration.

## One-time human setup

These steps need a person with VPS and registrar access (#24 covers hardening).

1. **DNS**: an `A` (and `AAAA` if used) record for the domain pointing to the VPS.
   Ports 80 and 443 must be open for Let's Encrypt.
2. **Directory** as the deploy user:
   ```sh
   sudo mkdir -p /srv/familyconnect && sudo chown deploy:deploy /srv/familyconnect
   ```
   Copy `docker-compose.staging.yml` (as `docker-compose.yml`), `Caddyfile` and
   `backup.sh` there (the deploy workflow refreshes them on every deploy).
3. **Secrets**: copy `.env.example` to `.env`, fill it in on the server, `chmod 600 .env`.
   Generate `POSTGRES_PASSWORD` and `JWT_SECRET` with `openssl rand -hex 32`. Hash the
   `/docs` password with `caddy hash-password` and double every `$` in the hash.
4. **Backups**: pick the second place (a member's machine or object storage reachable by
   `rsync` over SSH), set `BACKUP_REMOTE`, install `rsync`, and add the cron line from
   the top of `backup.sh`. Restore once to prove it works (`W4-N4`).
5. **First start**:
   ```sh
   cd /srv/familyconnect
   docker compose pull
   docker compose run --rm migrate
   docker compose up -d
   ./smoke.sh https://<domain>    # or run deploy/smoke.sh from a laptop
   ```

## Pipeline

`.github/workflows/deploy-staging.yml` runs on every push to `main` that touches `api/`,
`deploy/` or the workflow (or by hand):

1. **build**: builds the `runtime` and `migrate` targets and pushes
   `ghcr.io/<owner>/family-connect-api[-migrate]:<sha>` and `:main` to GHCR.
2. **deploy** (skipped while `STAGING_HOST` is unset): copies the deploy files over SSH,
   logs the VPS into GHCR with the job's short-lived token, runs `deploy.sh <sha>`
   (migrate, then `up --wait`), logs out, then runs `smoke.sh https://$STAGING_DOMAIN`.
   If any of that fails, it runs `deploy.sh --rollback`.

**Rollback** swaps only the image. A migration that already ran stays, so every
migration must keep the previous API working. To roll back by hand:
`ssh deploy@<host> /srv/familyconnect/deploy.sh --rollback`, or `deploy.sh <older-sha>`.

`.github/workflows/uptime.yml` calls `https://$STAGING_DOMAIN/health` every 15 minutes.
A failed run is the alert.

### GitHub settings a human must add

Create an environment named `staging` (Settings → Environments; optionally limit it
to `main`) and add:

| Kind | Name | Value |
|---|---|---|
| Secret | `STAGING_SSH_KEY` | Private key of a new key pair made only for CI; its public key goes in the deploy user's `~/.ssh/authorized_keys` |
| Secret | `STAGING_SSH_KNOWN_HOSTS` | `ssh-keyscan -t ed25519 <host>` output, checked against the fingerprint shown on the VPS console |
| Variable | `STAGING_HOST` | VPS IP or host name |
| Variable | `STAGING_SSH_USER` | `deploy` |
| Variable | `STAGING_DOMAIN` | The domain, without `https://` |

Add the two secrets to the `staging` environment and the three variables as
**repository** variables: the deploy job's `if:` and the uptime workflow run outside the
environment, so they cannot read environment variables. The app's own secrets (database password, JWT secret,
`/docs` password) are **not** GitHub secrets: they live only in the server `.env`.

## Checked locally

With `DOMAIN=localhost` (Caddy's internal CA), the locally built images and a throwaway
`.env`: migrations apply without network access, the API container is healthy as `node`,
`smoke.sh` passes, `/docs` returns 401 without credentials and 200 with them, HTTP
redirects to HTTPS, an authenticated WebSocket upgrade on `/v1/realtime` returns `101`
through Caddy, and `backup.sh` dumps, copies and restores the database and media.
With a local registry standing in for GHCR, `deploy.sh v1`, `deploy.sh v2` and
`deploy.sh --rollback` each end with a healthy API on the expected image.
