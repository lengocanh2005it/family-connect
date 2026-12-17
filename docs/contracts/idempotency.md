# Idempotency contract (W3-B5)

Audit of every create and command endpoint registered on `main` at `f2b3f39` (11 Dec 2026), taken from the
route table in `api/test/route-security.e2e-spec.ts`, which fails CI when a route is missing.
Part of #55. Spec: [06-technical-architecture.md](../srs/06-technical-architecture.md) (REST row:
"permission check + idempotency"), [08-edge-cases.md](../srs/08-edge-cases.md) and T13 in
[12-test-plan.md](../srs/12-test-plan.md).

Paths omit the `/v1` prefix. Tests are named `file › test name` under `api/test/`.

## Rules

1. A create command that the app may retry carries a **natural key** chosen by the client and stored
   under a unique constraint. Sending the same key twice, also concurrently, stores one record.
2. A client-chosen command key (`requestId`, `commandId`, `clientMessageId`, `sampleId`) is **scoped to its owner** (the caller), so one Profile cannot replay or block another
   Profile's command: two Profiles may use the same key and each gets its own record. The one exception
   is `POST /shares`: its constraint is owner-scoped since the #261 expand phase, but lookups stay
   global until the contract phase, so there a key owned by someone else still answers the outsider
   `404` (gap 4).
3. Commands that set a target state (stop, logout, edit, delete) are idempotent by nature and need no key.
   A command that cannot be told apart from a new one after it ran (leave, dissolve, remove a member:
   a fresh request against the changed state is the outsider `404`) still carries a key, so the retry
   after a lost response gets the first answer. Stop-all carries a `commandId` for a similar reason: a
   late replay must not stop a share started after the first call.
4. A generic `Idempotency-Key` header is added only when an endpoint has no natural key **and** a
   duplicate does harm. No endpoint on `main` meets both conditions (see "Endpoints without a key").

## Create and command endpoints on `main`

| Endpoint | Key and constraint | Same key twice | Same key, other body | Test |
|---|---|---|---|---|
| `POST /auth/register` | `email` (normalized), `profiles.email UNIQUE` | One Profile; the retry gets `409 EMAIL_ALREADY_EXISTS`, not a replay (the client logs in instead) | Same `409` | `auth.e2e-spec.ts › normalizes registration fields, preserves the password, and maps duplicate and invalid credentials` (concurrent: `201` + `409`) |
| `POST /auth/login` | None, by design | A new Auth Session per call | — | None needed (see below) |
| `POST /auth/refresh` | The refresh token, `refresh_tokens.token_hash UNIQUE` + rotation | One rotation; a replay of the old token is `401` | — | `auth.e2e-spec.ts › rotates once after the access JWT expires and leaves the replacement valid` |
| `POST /auth/logout` | The refresh token | `204` every time; session ended once | — | `auth.e2e-spec.ts › ends the matching session via a rotated token even when logout races a refresh` |
| `POST /families` | `requestId`, PK `family_create_requests(profile_id, request_id)` | `201`, then `200` with the same Family | `409 REQUEST_ID_CONFLICT` | `family.e2e-spec.ts › creates one Family and one active Owner for a concurrent retry`, `› scopes retry keys to the original Profile and rejects a changed name`, `› replays after transfer and refuses after access loss or dissolution` |
| `POST /families/:id/invites` | None, by spec: each call is a new single-use invite | Two invites | — | `family.e2e-spec.ts › creates independent invites and persists only their hashes` (see below) |
| `POST /invites/claim` | The invite token + membership PK `(family_id, user_id)` | Same user: same Family, one membership | Another user: `409 INVITE_ALREADY_USED` | `family.e2e-spec.ts › joins with a Family Invite Token and returns the same Family on retry`, `› lets only one Profile join when they claim the same Family Invite concurrently` |
| `POST /families/:id/leave` | `requestId`, PK `family_lifecycle_commands(profile_id, request_id)` | `204` again; one INACTIVE membership, one command row. A new `requestId` after leaving is `404` | `409 REQUEST_ID_CONFLICT` (other `transferToUserId`, or the key was used for another Family or another lifecycle command) | `family-lifecycle.e2e-spec.ts › member leave revokes shares, recipients and conversations, then replays idempotently`, `› owner transfer-and-leave promotes exactly one new Owner in one transaction` |
| `POST /families/:id/dissolve` | `requestId`, same table; the command row outlives the Family (`family_id` cleared, `target_family_id` kept) | `204` again, also after the Family is deleted. A new `requestId` is `404` | `409 REQUEST_ID_CONFLICT` when the key was used for another Family or another lifecycle command (unit: `family-lifecycle.use-cases.spec.ts`; no e2e) | `family-lifecycle.e2e-spec.ts › owner dissolve cascades, retains command and creation history, and replays after deletion` |
| `DELETE /families/:id/members/:userId` | `requestId` in the JSON body of the `DELETE`, same table | `204` again; one INACTIVE membership. A new `requestId` against the removed member is `404` | `409 REQUEST_ID_CONFLICT` (other target member, another Family or another lifecycle command) | `family-lifecycle.e2e-spec.ts › owner remove revokes the member; guards protect owner, self, inactive and outsider targets`, `› two concurrent removes leave one INACTIVE membership and one cleanup task` (two keys at once) |
| `POST /me/sharing/stop-all` | `commandId`, PK `stop_all_sharing_commands(profile_id, command_id)` | `204`, one command row, also concurrently; a replay does not stop a share started after it | — (the body has only the key) | `privacy.e2e-spec.ts › atomically stops multiple devices, retries and empty sets while preserving later consent` |
| `POST /me/deletion-requests` | `requestId`, PK `data_deletion_requests(profile_id, request_id)` + alias keys | The same receipt. One PENDING request per Profile, also for different keys sent at once (kept by a lock on the Profile row, not by a constraint); the test replays each key after the request is resolved | — (the body has only the key) | `privacy.e2e-spec.ts › keeps one pending deletion request, remembers aliases after resolution and never deletes` |
| `POST /shares` | `commandId`, `location_shares.command_id UNIQUE` (legacy global, kept during the #261 expand phase for rollback) plus `UNIQUE(owner_user_id, owner_command_id)`; another owner's key gives `404` | `201` with the same share, also concurrently; `404` once the caller left the share's Family | `409 COMMAND_ID_CONFLICT` when `familyId` or `expiry` differs (#125). Recipients are not compared: `PATCH` and member removal change them later | `location-share-replay.e2e-spec.ts › returns the original share for the same commandId and body`, `› answers 409 COMMAND_ID_CONFLICT when the expiry changes`, `› answers 409 COMMAND_ID_CONFLICT when the familyId changes`, `› gives the outsider 404 to a replay after the caller left the Family`; `idempotency.e2e-spec.ts › stores one share for the same commandId sent twice`, `› stores one share when the same commandId races`, `› hides another user's commandId behind the outsider 404` (the expand-phase layout is tested in `idempotency.e2e-spec.ts › writes the owner-scoped key alongside the legacy global key`, `› keeps the previous server insert and lookup shape usable on the migrated database`) |
| `PUT /shares/:id/location` | `sampleId`, `location_samples(share_id, client_sample_id) UNIQUE`; plus monotonic `seq` | `204`, one sample | The stored sample wins | `location-sharing.e2e-spec.ts › deduplicates sampleId in PostgreSQL even when the retry has a higher seq` |
| `POST /shares/:id/stop` | None needed: sets `STOPPED` | `204`, `revoked_at` set once | — | `location-sharing.e2e-spec.ts › T02/T03: shares a fresh sample with A2 only, then stops idempotently` |
| `POST /conversations/:id/messages` (TEXT) | `clientMessageId`, `messages(sender_id, client_message_id) UNIQUE` | Same message | `409 CLIENT_MESSAGE_ID_REUSED` | `chat.e2e-spec.ts › stores one message for the same clientMessageId sent twice (T13)`, `› stores one row when duplicates race (T13)`, `› answers 409 when a clientMessageId is reused with another body` |
| `POST /conversations/:id/messages` with `HELP` content (F20, #256) | `clientMessageId`, same constraint as TEXT | Same message, also concurrently | `409 CLIENT_MESSAGE_ID_REUSED` for another type, text or location snapshot, or a snapshot added or removed | `chat-help.e2e-spec.ts › stores one message and one inbox notification of its own for a duplicate send, also when the duplicates race`, `› answers 409 when the same clientMessageId carries another text or location` |
| `POST /conversations/:id/messages` with `LOCATION` content (F18, #275) | `clientMessageId`, same constraint as TEXT | Same message; the stored snapshot never changes, also for the same instant written in another zone | `409 CLIENT_MESSAGE_ID_REUSED` for a moved snapshot | `chat-location.e2e-spec.ts › never changes a stored snapshot when the same message is resent` (concurrency: the HELP and TEXT race tests use the same constraint and path) |
| `POST /conversations/:id/messages` with `PHOTO` content (F18, #42) | `clientMessageId`, same constraint as TEXT | Same message for the same `mediaId` | `409 CLIENT_MESSAGE_ID_REUSED` for another `mediaId` or another type | `chat-photo.e2e-spec.ts › returns the stored message on a retry and refuses a different media id` |
| `GET /families/:id/conversations/group` (get-or-create) | `conversations.group_family_id UNIQUE` | One group conversation | — | `chat.e2e-spec.ts › creates one group conversation per family, even on concurrent first access` |
| `POST /families/:id/conversations/direct` (get-or-create, #274) | The pair: `direct_pair_key` (sorted user IDs), `conversations(family_id, direct_pair_key) UNIQUE`, under locks on the Family row and both Profiles | `200` with the same conversation, also when both users open it at once. After a member left, the archived thread stays closed and the pair gets one new thread; its key is `<pair>:<uuid>`, so only the locks, not the unique index, keep it to one | — (the body is the key) | `chat-direct.e2e-spec.ts › gives both users one conversation when they open it at the same time`, `› opens a new DM after a rejoin and keeps the archived one closed`; `chat-direct.integration-spec.ts › opens one DM per pair when both members open it at once`; `family-lifecycle.e2e-spec.ts › concurrent direct creation converges on one thread before and after archival` |
| `POST /families/:id/moments` | `requestId`, `moments(author_id, request_id) UNIQUE` | `201`, then `200` with the same Moment | Other family or deleted Moment: `409 CONFLICT`; other caption or media: the original is returned (see gaps) | `moments.e2e-spec.ts › deduplicates moment creation by requestId and persists exactly one row in PostgreSQL`; **new:** `idempotency.e2e-spec.ts › stores one Moment when the same requestId races` |
| `POST /families/:id/places` (F08, #294) | None: the place itself is the key. No unique index; `name` (case-insensitive) + `lat` + `lon` in one audience (SHARED, or the creator's PRIVATE places) is checked under the Family lock that every place command takes | One Saved Place; the retry gets `409`, not a replay (the client reloads the list), also concurrently | Another name or position is a new place | `location-saved-places.e2e-spec.ts › validates coordinates, radius, names and rejects duplicates in the same audience`; **new:** `idempotency.e2e-spec.ts › stores one Saved Place when the same place is sent twice at once` |
| `POST /families/:id/checkins` (F09, #45, #294) | `requestId`, `checkins(family_id, user_id, request_id) UNIQUE`, under the Family lock | `201`, then `200` with the same check-in and one inbox notification, also concurrently | The original check-in is returned for another `placeId` or `type` (gap 6) | `location-saved-places.e2e-spec.ts › returns one event and one deduplicated notification for concurrent retries` |
| `POST /families/:id/media` | None | A second, unattached media object | — | None needed (see below) |
| `POST /moments/:id/comments` (#333) | `clientCommentId`, `moment_comments(author_id, client_comment_id) UNIQUE`. Optional, so an old build's null key stores a second comment | `201` with the original comment, also concurrently; not announced again | `409 CLIENT_COMMENT_ID_REUSED` for another text or another Moment; `410 GONE` once the original is deleted (the Moment still exists) | `moments.e2e-spec.ts › stores one comment for concurrent sends with the same clientCommentId (#333)` |

Routes that create nothing set a target state, so a retry changes nothing more: `GET`s (including
`POST /invites/preview`, which only reads, and the sync `…/changes` routes), `PATCH /me`,
`PATCH /shares/:id`, `PATCH`/`DELETE` on moments, comments and places, `POST
/families/:id/invites/:inviteId/revoke`, `PUT` and `DELETE /families/:id/members/me/status` (quick
status, #323: the last `PUT` wins, one status per member), `POST /conversations/:id/read` (#321: marks
the caller's unread rows read, `204` also when nothing is left), `POST /notifications/:id/read` and
`POST /notifications/read-all`.

## Pending

Nothing from the first audit is pending: the DM get-or-create (#274), `LOCATION` messages (#275) and
check-ins (#45) are on `main` and in the table above. Not on `main` yet:

| Endpoint | Owner | Expected key |
|---|---|---|
| Moment reactions (W3-H6; the Android bar from #325 has no API route yet) | Moments | If a reaction is one row per member and Moment set with `PUT`/`DELETE`, it is a target state and needs no key; a `POST` that adds a row needs a natural key and a same-key-twice test |

## Endpoints without a key

No generic `Idempotency-Key` is added. For each endpoint without a natural key:

- **`POST /auth/login`.** A retry creates a second Auth Session. It holds no data, ends at logout or
  expiry, and the client keeps only the last token pair. A key would add state for no benefit.
- **`POST /families/:id/invites`.** The spec makes each call an independent single-use invite that
  expires within the TTL. A duplicate is harmless; the Owner shares only the last one.
- **`POST /families/:id/media`.** A retried upload leaves an extra media object that no Moment refers to.
  Nobody sees it (only a Moment shows media), and the orphan cleanup job (#51,
  `retention.integration-spec.ts › deletes only true orphans and enqueues MEDIA_DELETE in the same
  transaction`) deletes it once it is old enough. The Moment itself is idempotent by `requestId`, so the outbox
  retry (W3-H1) never posts twice.
- **`POST /families/:id/places`.** The place is its own key (see the table); a generic key would
  only turn the retry's `409` into a replay, and places are not in the offline outbox.
- **`POST /moments/:id/comments`.** A natural key (`clientCommentId`) like `clientMessageId`, not a
  generic header (#333). A replay returns the original comment and does not notify again; the key is
  optional only so old builds keep working.

## Gaps found

1. **Fixed in #279: concurrent `POST /shares` with the same `commandId` returned `500`.** The repository
   mapped the unique violation only when `meta.target` named `command_id`. With `@prisma/adapter-pg`,
   Prisma 7 leaves `meta.target` empty and puts the index name in
   `meta.driverAdapterError.cause.constraint.index`, so the losers of the race got `500`
   (`[201, 500, 500, 201]` before the fix). The check now reads both shapes.
2. **Fixed in #283 (#125): `POST /shares` ignored a changed body on replay and skipped the membership check.**
   A replay now answers `409 COMMAND_ID_CONFLICT` for another `familyId` or `expiry` (like
   `REQUEST_ID_CONFLICT`) and the outsider `404` after membership loss. A client that retries a
   create must resend the original `expiry`, not a recomputed one.
3. **`POST /families/:id/moments` returns the original Moment for a changed caption, place or media.**
   Only a different family or a deleted Moment gives `409`. Low risk (the client resends the same body
   from its outbox); left to the moments owner.
4. **`POST /shares` keys are global in behavior, owner-scoped in constraint (rule 2, expand phase #261).**
   The migration added `owner_command_id` with `UNIQUE(owner_user_id, owner_command_id)`, backfilled
   from `command_id`, and kept the legacy global unique on `command_id` so the previous server version
   keeps working unchanged against the migrated database (it reads/writes only `command_id`, leaving
   `owner_command_id` null on its rows). Lookups stay global for now, so a user who sends someone
   else's `commandId` first still makes the real owner's create answer `404` (a random UUID makes this
   impractical). Dropping the legacy global index is the contract phase, after every older server
   version has been retired; that migration must first backfill `owner_command_id` from `command_id`
   for rows previous versions inserted during the expand window (left `NULL`), or their delayed
   retries would stop matching.
5. **Replay status differs:** `POST /families`, moments and check-ins answer `200` on replay,
   `POST /shares` and messages answer `201`, and the DM get-or-create answers `200` every time. Android treats any `2xx` as success. New endpoints should use `201` for the
   first create and `200` for a replay.
6. **`POST /families/:id/checkins` returns the original check-in for a changed body.** A retry with the
   same `requestId` and another `placeId` or `type` gets `200` with the first check-in instead of `409
   REQUEST_ID_CONFLICT`. Same class as gap 3 and low risk (the outbox resends the same body); left to the
   saved-places owner (#294). No `500` or duplicate row was found on any route.
