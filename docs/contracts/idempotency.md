# Idempotency contract (W3-B5)

Audit of every create endpoint registered on `main` at `d624412` (8 Dec 2026), taken from the
route table in `api/test/route-security.e2e-spec.ts`, which fails CI when a route is missing.
Refs #55. Spec: [06-technical-architecture.md](../srs/06-technical-architecture.md) (REST row:
"permission check + idempotency"), [08-edge-cases.md](../srs/08-edge-cases.md) and T13 in
[12-test-plan.md](../srs/12-test-plan.md).

Paths omit the `/v1` prefix. Tests are named `file › test name` under `api/test/`.

## Rules

1. A create command that the app may retry carries a **natural key** chosen by the client and stored
   under a unique constraint. Sending the same key twice, also concurrently, stores one record.
2. The key is **scoped to its owner** (the caller), so one user cannot replay or block another user's
   command. A key owned by someone else answers the outsider `404`.
3. Commands that set a target state (stop, logout, edit, delete) are idempotent by nature and need no key.
4. A generic `Idempotency-Key` header is added only when an endpoint has no natural key **and** a
   duplicate does harm. No endpoint on `main` meets both conditions (see "Endpoints without a key").

## Create endpoints on `main`

| Endpoint | Key and constraint | Same key twice | Same key, other body | Test |
|---|---|---|---|---|
| `POST /auth/register` | `email` (normalized), `profiles.email UNIQUE` | One Profile; the retry gets `409 EMAIL_ALREADY_EXISTS`, not a replay (the client logs in instead) | Same `409` | `auth.e2e-spec.ts › normalizes registration fields, preserves the password, and maps duplicate and invalid credentials` (concurrent: `201` + `409`) |
| `POST /auth/login` | None, by design | A new Auth Session per call | — | None needed (see below) |
| `POST /auth/refresh` | The refresh token, `refresh_tokens.token_hash UNIQUE` + rotation | One rotation; a replay of the old token is `401` | — | `auth.e2e-spec.ts › rotates once after the access JWT expires and leaves the replacement valid` |
| `POST /auth/logout` | The refresh token | `204` every time; session ended once | — | `auth.e2e-spec.ts › ends the matching session via a rotated token even when logout races a refresh` |
| `POST /families` | `requestId`, PK `family_create_requests(profile_id, request_id)` | `201`, then `200` with the same Family | `409 REQUEST_ID_CONFLICT` | `family.e2e-spec.ts › creates one Family and one active Owner for a concurrent retry`, `› scopes retry keys to the original Profile and rejects a changed name`, `› replays after transfer and refuses after access loss or dissolution` |
| `POST /families/:id/invites` | None, by spec: each call is a new single-use invite | Two invites | — | `family.e2e-spec.ts › creates independent invites and persists only their hashes` (see below) |
| `POST /invites/claim` | The invite token + membership PK `(family_id, user_id)` | Same user: same Family, one membership | Another user: `409`/`410` | `family.e2e-spec.ts › joins with a Family Invite Token and returns the same Family on retry`, `› lets only one Profile join when they claim the same Family Invite concurrently` |
| `POST /shares` | `commandId`, `location_shares.command_id UNIQUE` (global; another owner's key gives `404`) | `201` with the same share, also concurrently | **Gap:** the original share is returned and the change ignored (#125) | **New:** `idempotency.e2e-spec.ts › stores one share for the same commandId sent twice`, `› stores one share when the same commandId races`, `› hides another user's commandId behind the outsider 404` |
| `PUT /shares/:id/location` | `sampleId`, `location_samples(share_id, client_sample_id) UNIQUE`; plus monotonic `seq` | `204`, one sample | The stored sample wins | `location-sharing.e2e-spec.ts › deduplicates sampleId in PostgreSQL even when the retry has a higher seq` |
| `POST /shares/:id/stop` | None needed: sets `STOPPED` | `204`, `revoked_at` set once | — | `location-sharing.e2e-spec.ts › T02/T03: shares a fresh sample with A2 only, then stops idempotently` |
| `POST /conversations/:id/messages` (TEXT) | `clientMessageId`, `messages(sender_id, client_message_id) UNIQUE` | Same message | `409 CLIENT_MESSAGE_ID_REUSED` | `chat.e2e-spec.ts › stores one message for the same clientMessageId sent twice (T13)`, `› stores one row when duplicates race (T13)`, `› answers 409 when a clientMessageId is reused with another body` |
| `GET /families/:id/conversations/group` (get-or-create) | `conversations.group_family_id UNIQUE` | One group conversation | — | `chat.e2e-spec.ts › creates one group conversation per family, even on concurrent first access` |
| `POST /families/:id/moments` | `requestId`, `moments(author_id, request_id) UNIQUE` | `201`, then `200` with the same Moment | Other family or deleted Moment: `409 CONFLICT`; other caption or media: the original is returned (see gaps) | `moments.e2e-spec.ts › deduplicates moment creation by requestId and persists exactly one row in PostgreSQL`; **new:** `idempotency.e2e-spec.ts › stores one Moment when the same requestId races` |
| `POST /families/:id/media` | None | A second, unattached media object | — | None needed (see below) |
| `POST /moments/:id/comments` | None | A second comment | — | None needed (see below) |

Routes that create nothing (`GET`s, `PATCH /me`, `PATCH /shares/:id`, `PATCH`/`DELETE` on moments
and comments) set a target state, so a retry changes nothing more.

## Pending in open PRs

Not on `main` yet; listed so the next pass of this audit can check them. Chat files are not touched here.

| Endpoint | PR | Key | Expected behaviour |
|---|---|---|---|
| `POST /families/:id/conversations/direct` (DM get-or-create, W2-B3) | #274 | `direct_pair_key` (sorted user IDs) `UNIQUE` | Both users at once get one conversation |
| `POST /conversations/:id/messages` with `LOCATION` content (W2-B4) | #275 | `clientMessageId`, same constraint as TEXT | Same message on retry; `409` when the key is reused with other content |
| Check-in (F09, #45) | None yet | `requestId`, `UNIQUE(author_id, request_id)` (the outbox, W3-H1, retries check-ins with it) | Same check-in on retry; add a same-key-twice test with the endpoint |

## Endpoints without a key

No generic `Idempotency-Key` is added. For each endpoint without a natural key:

- **`POST /auth/login`.** A retry creates a second Auth Session. It holds no data, ends at logout or
  expiry, and the client keeps only the last token pair. A key would add state for no benefit.
- **`POST /families/:id/invites`.** The spec makes each call an independent single-use invite that
  expires within the TTL. A duplicate is harmless; the Owner shares only the last one.
- **`POST /families/:id/media`.** A retried upload leaves an extra media object that no Moment refers to.
  Nobody sees it (only a Moment shows media), and orphan cleanup (W3-N4, `08-edge-cases.md`: "cleanup by a
  job based on file age", not on `main` yet) deletes it. The Moment itself is idempotent by `requestId`, so the outbox
  retry (W3-H1) never posts twice.
- **`POST /moments/:id/comments`.** A retry after a lost response shows the comment twice. Comments are
  not in the offline outbox (W3-H1 covers messages, posts and check-ins), so a duplicate needs a manual
  resend, and the author can delete it. Not clearly required, so no change here. If comments join the
  outbox, the moments owner should add a natural key (`clientCommentId`, `UNIQUE(author_id,
  client_comment_id)`) like `clientMessageId`, not a generic header.

## Gaps found

1. **Fixed in this PR: concurrent `POST /shares` with the same `commandId` returned `500`.** The repository
   mapped the unique violation only when `meta.target` named `command_id`. With `@prisma/adapter-pg`,
   Prisma 7 leaves `meta.target` empty and puts the index name in
   `meta.driverAdapterError.cause.constraint.index`, so the losers of the race got `500`
   (`[201, 500, 500, 201]` before the fix). The check now reads both shapes.
2. **#125: `POST /shares` ignores a changed body on replay and skips the membership check.** Tracked in
   #125 and fixed in a separate PR (`409` like `REQUEST_ID_CONFLICT`, outsider `404` after membership loss).
3. **`POST /families/:id/moments` returns the original Moment for a changed caption, place or media.**
   Only a different family or a deleted Moment gives `409`. Low risk (the client resends the same body
   from its outbox); left to the moments owner.
4. **Replay status differs:** `POST /families` and moments answer `200` on replay, `POST /shares` and
   messages answer `201`. Android treats any `2xx` as success. New endpoints should use `201` for the
   first create and `200` for a replay.
