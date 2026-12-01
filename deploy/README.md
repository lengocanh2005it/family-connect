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

## Checked locally

With `DOMAIN=localhost` (Caddy's internal CA), the locally built images and a throwaway
`.env`: migrations apply without network access, the API container is healthy as `node`,
`smoke.sh` passes, `/docs` returns 401 without credentials and 200 with them, HTTP
redirects to HTTPS, an authenticated WebSocket upgrade on `/v1/realtime` returns `101`
through Caddy, and `backup.sh` dumps, copies and restores the database and media.
