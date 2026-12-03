# Idempotency contract (W3-B5, part 1)

Audit of every mutating endpoint on `main` at `c9a8740` (1 Dec 2026). Refs #55.
Spec: [06-technical-architecture.md](../srs/06-technical-architecture.md) (REST row: "permission check
+ idempotency"), [07-database-design.md](../srs/07-database-design.md) Section 7.4, and the test plan
line in [12-test-plan.md](../srs/12-test-plan.md) Section 12.2: "Retrying with the same
`client_message_id`, `client_sample_id` or `requestId` creates no duplicate record."

Paths omit the `/v1` prefix. Test references are `api/test/<file>:<line>`.

During the expand compatibility window, `OWNER_SCOPED_COMMAND_IDS` stays `false` so the previous server semantics remain active. Enable it only after old server versions are retired.

## Rules

1. Every create command carries a **natural key** chosen by the client and stored under a unique
   constraint. A retry with the same key never creates a second record.
2. The key is **scoped to its owner** (the caller, or the parent resource the caller owns), so one user
   cannot replay or block another user's command. A key owned by someone else returns `404`, like any
   resource outside the caller's reach.
3. Commands that only change state to a target value (stop, logout, set display name) are idempotent by
   nature and need no key.
4. A generic `Idempotency-Key` header is added only when an endpoint has no natural key **and** a
   duplicate would do harm. No endpoint on `main` meets both conditions today (see "Proposals").

## Endpoints on `main`

| Endpoint | Natural key | Scope | Replay with the same key | Same key, different body | Test that covers it |
|---|---|---|---|---|---|
| `POST /auth/register` | `email` (trimmed, lowercased), `profiles.email UNIQUE` | Global | `409 EMAIL_ALREADY_EXISTS`; one Profile | Same `409`; the first body wins | `auth.e2e-spec.ts:250` (two concurrent registers give `201` + `409`) |
| `POST /auth/login` | None, by design | — | Each call starts a new Auth Session | — | Not idempotent on purpose; see Proposals |
| `POST /auth/refresh` | The refresh token itself, `refresh_tokens.token_hash UNIQUE` + `rotated_at` | Its Auth Session | First call `200`, every retry `401`; one rotation; the current token stays valid (ADR 0004) | — (body is only the token) | `auth.e2e-spec.ts:315` (two concurrent refreshes give `[200, 401]`) |
| `POST /auth/logout` | The refresh token (also a rotated one) | Its Auth Session | Always `204`; `ended_at` set once | — | `auth.e2e-spec.ts:282` (unknown token `204`), `:352` (logout racing a refresh) |
| `PATCH /me` | None needed: sets a value | Caller | `200` with the same Profile | Last write wins | `auth.e2e-spec.ts:153` |
| `POST /families` | `requestId` (UUID), PK `family_create_requests(profile_id, request_id)` | Caller's Profile | `201` first, `200` with the same Family on retry; one Family, one Owner | `409 REQUEST_ID_CONFLICT` | `family.e2e-spec.ts:498` (concurrent), `:527` (scoped per Profile, changed name), `:552` (after transfer, access loss, dissolution) |
| `POST /families/:id/invites` | None, by spec | — | Each call creates a new single-use invite (`04-specs-account-family.md:52`) | — | `family.e2e-spec.ts:322` (independent invites); see Proposals |
| `POST /shares` | `commandId` (at most 128 characters), `current rows use UNIQUE(owner_user_id, owner_command_id) while legacy command_id remains globally unique during the expand phase` | Caller; another user's key never matches, so it can neither be read nor blocked. A replay by an owner who is no longer an active member of the share's family gets `404` | `201` with the original share, also for concurrent retries | `409 COMMAND_ID_CONFLICT` when `familyId`, `expiry` or `recipients` differ (#125) | **New:** `idempotency.e2e-spec.ts` "returns one share for the same commandId sent twice, also concurrently", "answers 409 COMMAND_ID_CONFLICT ...", "answers the outsider 404 to a replay after the caller lost membership", "refuses another user's commandId" and "does not let another member block the caller's commandId" |
| `PUT /shares/:id/location` | `sampleId`, `location_samples(share_id, client_sample_id) UNIQUE`; plus monotonic `seq` | Share | `204`; one sample; an older or equal `seq` is ignored | The stored sample wins; the new body is ignored | `family.e2e-spec.ts:206` (same `seq` twice), `:223` (four concurrent uploads, same and different `sampleId`) |
| `POST /shares/:id/stop` | None needed: sets `STOPPED` | Share owner | `204`; `revoked_at` set once and never moved | — | **New:** `idempotency.e2e-spec.ts` "stops a share once and answers 204 to every retry" (also the outsider `404` and the malformed ID `400`) |
| `PATCH /shares/:id` | None needed: sets visibility/recipients | Share owner | Not implemented: the handler throws, so it returns `500` | — | None |

Read-only routes (`GET /me`, `GET /families`, `GET /families/:id`, `GET /families/:id/members`,
`GET /families/:id/locations`) and the WebSocket `echo` message create nothing.

## Pending endpoints (being built in other PRs)

These are not on `main` yet. Each row says what its PR must provide, so part 2 of this audit can check it.

| Endpoint | Natural key | Scope | Expected replay behaviour | Test to add with the feature |
|---|---|---|---|---|
| `POST /conversations/:id/messages` (chat, `W1-B5`) | `clientMessageId`, `UNIQUE(sender_id, client_message_id)` | Sender | Return the existing message (same server ID) | T13: same `clientMessageId` twice gives one row (`W1-B6`) |
| `POST /families/:id/moments` (moments) | `requestId` | Author | Return the existing moment | Same `requestId` twice gives one moment |
| `POST /families/:id/checkins` (check-in, F09) | `requestId` | Author | Return the existing check-in | Same `requestId` twice gives one check-in |
| `POST /invites/claim` (`W2-N1`) | The invite token, plus `(family_id, user_id)` membership PK | Claimant | Same user again: success, no second membership. Another user: `409`/`410` | Replayed and racing claims give one membership (`W2-N2`) |
| DM get-or-create (`W2-B3`) | `direct_pair_key` (sorted user IDs) | Pair | Return the existing conversation | Both users at once give one conversation |
| Leave, transfer ownership, remove member (`W2-N4`, `W2-N5`) | None needed: target state | Family | Retry returns success or the current state | Retry after success changes nothing |
| `PUT` / `DELETE /families/:id/members/me/status` | None needed: target state | Caller | `PUT` overwrites, `DELETE` is a no-op the second time | Retry test with the feature |
| Notifications mark read / mark all read (`W3-B1`) | None needed: target state | Recipient | No-op the second time | Retry test with the feature |
| Notification creation (`W2-B7`, internal) | Dedup key `(recipient, event type, entity)` | Recipient | One notification per event | Same event twice gives one row |

## Gaps found

1. **Fixed in this PR — concurrent `POST /shares` with the same `commandId` returned `500`.**
   `PrismaLocationShareRepository.create` mapped a unique violation to `COMMAND_ID_CONFLICT` only when
   `err.meta.target` named `command_id`. With the `@prisma/adapter-pg` driver adapter, Prisma 7 does not
   set `meta.target`; it reports `meta.driverAdapterError.cause.constraint.index =
   "location_shares_command_id_key"`. So the race path re-threw the raw Prisma error and the losers got
   `500` (seen in the new e2e test before the fix: `[201, 500, 500, 500]`). The fix checks both shapes.
   Any other repository that inspects `meta.target` has the same problem; today none does
   (`prisma-auth.repository.ts` checks only the code).
2. **Fixed (#125) — `POST /shares` ignored a changed body on replay.** A retry with the same `commandId`
   but a different `familyId`, expiry or recipients silently returned the original share with `201`.
   The replay now compares `familyId`, `expiry` and the recipient set (order and repeats ignored) with
   the stored share and returns `409 COMMAND_ID_CONFLICT` on any difference, like
   `409 REQUEST_ID_CONFLICT` on `POST /families`. Documented in Swagger.
3. **Fixed (#125) — `POST /shares` replayed without a membership check.** The replay now runs
   `FamilyAccessPolicy` on the stored share's family before comparing the body, so a caller who lost
   active membership gets the outsider `404`, as `POST /families` does.
4. **Fixed (#125) — `POST /shares/:id/stop` did not validate the ID.** A malformed ID reached Prisma and
   returned `500` (confirmed by the new e2e test before the fix). The route now uses `ParseUUIDPipe`
   and returns `400 VALIDATION_FAILED`.
5. **`PATCH /shares/:id` is a stub** that throws, so it returns `500`. It is documented in Swagger as if it
   worked.
6. **`POST /shares` returns `201` on replay**, while `POST /families` returns `200`. Both are valid, but the
   Android client must treat both codes as success. Pick one rule for new endpoints: this audit suggests
   `201` for the first create and `200` for a replay, like `POST /families`.
7. **Fixed (security review) — `POST /shares` keys were global.** `command_id` was `UNIQUE` on its
   own, so a user who learned or guessed another user's `commandId` could use it first and every later
   `POST /shares` by the real owner with that key got `404`. The expand migration adds nullable
   `owner_command_id`, backfills it from `command_id`, and adds `UNIQUE(owner_user_id,
   owner_command_id)` while retaining the legacy global key for rollback compatibility. New writes
   use the owner-scoped key and a globally unique legacy value when needed. The key is capped at 128
   characters: a longer, incompressible key overflowed the btree index row and returned `500`.

## Proposals: endpoints without a natural key

- **`POST /auth/login`.** A retried login creates a second Auth Session. The extra session is harmless: it
  holds no data, ends at logout or after 30 days, and the client keeps only the last token pair. A key
  would add state for no benefit. **No change.**
- **`POST /families/:id/invites`.** The spec makes each call an independent invite. A duplicate invite
  expires within the TTL (at most one hour) and is single use. **No change.** If the Owner screen ever
  needs "show the same QR after a lost response", the client should re-create, not replay.
- **Generic `Idempotency-Key`.** Not needed for any endpoint on `main`. Revisit for media upload (`W2-T2`):
  if the upload route has no client-chosen ID, either add one (`uploadId`) or rely on orphan cleanup
  (`W3-N4`) to delete duplicate files that were never attached.
