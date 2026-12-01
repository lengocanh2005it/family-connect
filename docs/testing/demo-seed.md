# Demo and device-test seed

`api/scripts/seed-demo.ts` fills a local or staging database with synthetic data so the two-phone runs (#61, #64) and the demo recording (#68) start from a known state.

## What it creates

| Row | Details |
|---|---|
| 4 Profiles | `owner-a@`, `member-a@`, `member-a2@`, `outsider-b@demo.familyconnect.test`. Each gets a new random 24-character password on every run. |
| Demo Family A | Owner A (`OWNER`), Member A and Member A2 (`MEMBER`). |
| Demo Family B | Outsider B (`OWNER`). Use this account for every "user from another family gets 404" check. |
| 1 location share | Owner A, visible to the whole Family A, `ACTIVE`, expires 2 hours after the run. |
| 4 location samples | A short walk around "Demo Park", a fictional park (centre `10.7743, 106.6922`), one minute apart, accuracy 25 m down to 9 m, battery 81 % to 79 %. The newest is `FRESH` for 2 minutes after the run, then `STALE`. |

Chat messages and notifications are skipped until their tables are on `main`. The script prints `Skipped: ...` for them.

## Run it

From `api/`, with migrations applied:

```bash
SEED_DEMO=1 DATABASE_URL=postgresql://family:family@localhost:5432/familyconnect bun run seed:demo
```

The script prints a table of emails, passwords and profile ids, then the family and share ids. Paste it into your own runbook copy. **The passwords are printed only once.** Do not commit them, post them in an issue, or paste them into an AI agent.

### Against staging

The API image does not contain the script, so run it from your laptop against the staging database:

1. Open a tunnel to the staging Postgres, for example `ssh -N -L 15432:localhost:5432 <staging-host>` (the Postgres port must not be public).
2. In another terminal, from `api/` on an up-to-date `main`:
   ```bash
   SEED_DEMO=1 DATABASE_URL=postgresql://<user>:<password>@localhost:15432/<db> bun run seed:demo
   ```
   Take the user, password and database name from the server-side env file. Type them yourself; never give them to an agent.
3. Close the tunnel.

Run it again just before a session if you need a `FRESH` marker or a share that has not expired.

## Safety

- It refuses to run unless `SEED_DEMO=1` is set.
- It refuses when `NODE_ENV=production` or the database URL contains `prod` (any case). Do not run it against the production server used for `v1.0.0`; create the accounts there through the app instead.
- Re-running is safe. It deletes only Profiles whose email ends in `@demo.familyconnect.test`, the rows that cascade from them, and families whose every member is such a Profile. A family with a real member is kept; only the demo membership is removed.
- All coordinates are synthetic. Do not replace them with a real home or school address.

## Tests

`api/test/seed-demo.integration-spec.ts` (run with `bun run test:integration`) checks the guard, that a seeded password verifies with the real argon2 hasher, and that a second run replaces the demo rows without touching other rows.
