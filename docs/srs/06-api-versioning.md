# 6.7. API Versioning and Backward Compatibility

> Part of [06. Technical Architecture](06-technical-architecture.md). Like the rest of the SRS, the values below (support window, thresholds) are proposals, not measured results.

## Why this matters here

A mobile app cannot be updated on demand. Users keep old builds for weeks, a phone in a demo may run a different build from the others, and the Room outbox (Section 7.3) can hold commands that an older build created while offline. The server therefore has to keep serving older app builds correctly while the API evolves.

## 6.7.1. Versioning scheme

- **URI major version:** every business endpoint lives under `/v1/...`. Only the major version appears in the URL.
- **In NestJS:** `app.enableVersioning({ type: VersioningType.URI, defaultVersion: '1' })`. Operational endpoints (`/health`, `/docs`) are version-neutral and stay unversioned.
- **Section 7.4** lists paths without the prefix. The real path is `/v1` plus the listed path, for example `POST /v1/families`.
- **Android:** the Retrofit base URL is the host root; each API interface declares paths that start with `v1/`.
- **Minor and patch changes** never change the URL. They follow the compatibility rules below.

## 6.7.2. Compatibility rules

Within one major version, a change is allowed only if an existing client keeps working without any change.

| Non-breaking (allowed inside `/v1`) | Breaking (requires a new major version) |
|---|---|
| Add a new endpoint | Remove or rename an endpoint, field or enum value |
| Add an optional field to a response | Change a field's type, format or meaning |
| Add an optional request field with a default that keeps the old behavior | Make an optional request field required |
| Add a new enum value, because clients must tolerate unknown values (6.7.3) | Tighten validation so that previously valid requests are rejected |
| Add a new error `code` | Change the error envelope, status codes or error `code` of an existing case |
| Loosen validation | Change authentication or authorization rules for an existing call |
| Make a response faster or more accurate | Change ordering, pagination or idempotency semantics |

If in doubt, treat the change as breaking.

## 6.7.3. Tolerant-reader rules

**Android client**
- Decode with `ignoreUnknownKeys = true` (already set in `NetworkModule`).
- Unknown enum values map to an `UNKNOWN` case instead of failing the whole response. Use `coerceInputValues` and defaults for new fields.
- New response fields are nullable or have defaults in the Kotlin DTO. Never depend on field order.
- Unknown error `code` values fall back to a generic error message.

**Server**
- `ValidationPipe` runs with `whitelist: true` and does **not** reject unknown properties; it strips them. A newer client talking to an older server therefore still works, and mass-assignment protection is kept.
- New request fields are optional, and omitting them keeps the previous behavior.
- Errors use one stable envelope: `{ "code": "...", "message": "..." }`. The `code` values are part of the contract.
- List endpoints use **opaque cursors**, so the ordering or paging internals can change without breaking clients.
- WebSocket hints are sent as `{ "event": "hint", "data": { "v": 1, "type": "...", ... } }`: the outer frame is the Nest `WsAdapter` routing envelope, and the version field `v` sits inside `data`. Clients ignore unknown `type` and `v` values. A hint only tells the client what to refetch; it carries no data that the client must parse. The exact frames are defined in [`docs/contracts/realtime-hints.md`](../contracts/realtime-hints.md), which is the source of truth.

## 6.7.4. Release order and minimum app version

- **Deploy the server first, then release the app.** The server must accept the current app build and the previous one (proposal: at least N and N-1).
- Every request carries `X-Client-Platform: android` and `X-Client-Version: <versionName>`.
- The server has a `MIN_SUPPORTED_APP_VERSION` setting. A request from an older build gets `426 Upgrade Required` with the error code `APP_UPDATE_REQUIRED`. The app then shows an update prompt and keeps cached data readable.
- `POST /v1/auth/refresh` and `POST /v1/auth/logout` are exempt from the minimum version check. Older app builds can still renew or end an existing Auth Session. Register and login follow the minimum version check.
- A forced upgrade is the last resort. Prefer keeping the old behavior working.

## 6.7.5. Deprecation and sunset

When `/v2` is introduced:

1. `/v1` keeps working for a defined window (proposal for the course project: at least 4 weeks, and at least one full app release cycle).
2. `/v1` responses carry the `Deprecation` and `Sunset` HTTP headers, so the app and logs can see the date.
3. The server logs request counts per version and per `X-Client-Version`.
4. `/v1` is removed only after the sunset date **and** when its traffic is negligible. After removal it returns `410 Gone` with a clear error code.

## 6.7.6. Offline outbox and local data

- Each `sync_outbox` entry stores the `api_version` and `app_version` it was created with, together with its idempotency key. Idempotency keys keep the same meaning across versions.
- A command queued by an old build must still be accepted after a server update, as long as that version is inside the support window.
- Room migrations must **preserve** `sync_outbox` and `moment_drafts`. Destructive migration is not allowed for these tables.
- If the server answers a queued command with `410 Gone` or `426`, the outbox marks it `FAILED` with a clear reason and does not retry endlessly (consistent with Flow D in Section 5).

## 6.7.7. Database changes (expand and contract)

Prisma migrations must not break the previous server version, so that a rollback to the previous image still works against the migrated database.

1. **Expand:** add the new column or table as nullable or with a default.
2. **Deploy** code that writes both the old and the new shape.
3. **Backfill** existing rows.
4. **Contract:** drop the old column in a later release, never in the same release that stops using it.

A rename is always done as add + copy + drop across separate releases.

## 6.7.8. Enforcement

- **OpenAPI is the contract.** `@nestjs/swagger` generates it. At each release, a snapshot of the `/v1` spec is stored (proposal: `api/openapi/v1.json`).
- **CI breaking-change check:** run [`oasdiff`](https://github.com/oasdiff/oasdiff) with `oasdiff breaking <previous-release-spec> <current-spec>`. Any breaking difference on `/v1` fails the build.
  - **How it runs today:** the `API contract` workflow (`.github/workflows/api-contract.yml`) runs on every pull request that touches `api/**`. It exports the spec of the pull request and of its base branch with `bun run openapi:export` (from `api/`; it builds the real `AppModule` without a database), prints the full changelog, and fails on any `ERR`-level breaking change. Run it locally with `bun run openapi:export /tmp/head.json`, do the same on the base branch, then `oasdiff breaking /tmp/base.json /tmp/head.json`.
  - **Intentional breaking change:** prefer a new `/v2` route next to the old one (6.7.5). When that is not worth it, for example because no released app build uses the endpoint yet, a reviewer who is not the author adds the `breaking-change-approved` label to the pull request. The check still lists the breaking changes but no longer fails. The pull request body must say what breaks, why, and which Kotlin DTOs were updated; tell the Android owner before merging. The label also covers later commits, so the reviewer reads the changelog again before merging.
- **Golden fixtures:** keep request/response samples from the previous release. Server e2e tests send them, and Kotlin DTO tests decode them.
- **Pull-request checklist for any API change:** is it listed as non-breaking in 6.7.2? Is the new field optional or defaulted? Does the Kotlin DTO tolerate it? Does a database change follow expand/contract?
