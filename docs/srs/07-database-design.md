# 07. Database Design

> **Source of truth:** `api/prisma/schema.prisma` and its 23 migrations. This page matches the schema of 24 December 2026. Location data has short retention; the app keeps no permanent tracking history.

## 7.1. ERD overview

Every line is a foreign key, named by its column. `|o` marks an optional reference.

```mermaid
erDiagram
    profiles ||--o{ stop_all_sharing_commands : profile_id
    profiles ||--o{ data_deletion_requests : profile_id
    profiles ||--o{ auth_sessions : profile_id
    profiles ||--o{ family_create_requests : profile_id
    profiles ||--o{ family_lifecycle_commands : profile_id
    profiles ||--o{ family_members : user_id
    profiles |o--o{ family_invites : created_by
    profiles |o--o{ family_invites : claimed_by
    profiles ||--o{ location_shares : owner_user_id
    profiles ||--o{ location_share_recipients : recipient_user_id
    profiles ||--o{ notifications : recipient_id
    profiles |o--o{ notifications : actor_id
    profiles ||--o{ conversation_members : user_id
    profiles ||--o{ messages : sender_id
    profiles ||--o{ media_objects : uploader_id
    profiles ||--o{ moments : author_id
    profiles ||--o{ moment_comments : author_id
    profiles ||--o{ moment_reactions : user_id
    profiles ||--o{ saved_places : created_by
    profiles ||--o{ checkins : user_id
    data_deletion_requests ||--o{ data_deletion_request_keys : canonical_request_id
    auth_sessions ||--o{ refresh_tokens : session_id
    families |o--o{ family_create_requests : family_id
    families |o--o{ family_lifecycle_commands : family_id
    families ||--o{ family_members : family_id
    families ||--o{ family_invites : family_id
    families ||--o{ location_shares : family_id
    families ||--o{ notifications : family_id
    families ||--o{ conversations : family_id
    families ||--o{ media_objects : family_id
    families ||--o{ moments : family_id
    families ||--o{ saved_places : family_id
    families ||--o{ checkins : family_id
    location_shares ||--o{ location_share_recipients : share_id
    location_shares ||--o{ location_samples : share_id
    conversations ||--o{ conversation_members : conversation_id
    conversations ||--o{ messages : conversation_id
    media_objects |o--o{ messages : media_id
    media_objects ||--o{ moment_media : media_id
    moments ||--o{ moment_media : moment_id
    moments ||--o{ moment_comments : moment_id
    moments ||--o{ moment_reactions : moment_id
    saved_places ||--o{ checkins : place_id
    family_cleanup_tasks
```

## 7.2. Data dictionary

`?` marks a nullable column.

| Table | Columns | Security / business rules |
|---|---|---|
| `profiles` | `id PK`, `email UNIQUE`, `password_hash`, `display_name`, `avatar_path?`, `created_at` | Only the account owner can update. The Argon2id hash is never returned by the API. `avatar_path` is the private storage path of the profile picture; the API returns only an opaque version of it. |
| `stop_all_sharing_commands` | `profile_id + command_id PK`, `executed_at` | Makes "stop all sharing" safe to retry (ADR 0008). |
| `data_deletion_requests` | `profile_id + request_id PK`, `state (PENDING / RESOLVED)`, `created_at`, `resolved_at?` | At most one `PENDING` request per Profile (partial unique index). Requests are resolved by hand. |
| `data_deletion_request_keys` | `profile_id + request_id PK`, `canonical_request_id` | Maps a retried request ID to the request that was actually stored. |
| `auth_sessions` | `id PK`, `profile_id`, `expires_at`, `ended_at?`, `created_at` | One independent session per login with a fixed expiry. Logout ends only the matching session. |
| `refresh_tokens` | `id PK`, `session_id`, `token_hash UNIQUE`, `rotated_at?`, `created_at` | Stores only hashes. A rotated token can still identify its session for logout. |
| `families` | `id PK`, `name`, `created_at` | The Family Owner is the member with the `OWNER` role (ADR 0002). |
| `family_create_requests` | `profile_id + request_id PK`, `original_name`, `family_id?` | Records one creation per Profile and request. `family_id` clears when the Family is deleted; the used key lives until its Profile is deleted (ADR 0005). |
| `family_lifecycle_commands` | `profile_id + request_id PK`, `action (LEAVE / DISSOLVE / REMOVE)`, `family_id?`, `target_family_id`, `transfer_to_user_id?` | Retry record for leave, dissolve and remove. `target_family_id` keeps the original Family after `family_id` clears. |
| `family_cleanup_tasks` | `id PK`, `dedup_key UNIQUE`, `kind (MEDIA_DELETE / REALTIME_EVICT)`, `family_id`, `user_id?`, `storage_path?`, `attempts`, `next_attempt_at`, `last_error?`, `completed_at?`, `created_at` | Work done after the commit and retried by a worker: deleting photo files and closing live connections. It has no foreign keys, so tasks survive the deletion of the Family. |
| `family_members` | `family_id + user_id PK`, `role (OWNER / MEMBER)`, `status (ACTIVE / INACTIVE)`, `joined_at`, `status_text?`, `status_emoji?`, `status_expires_at?`, `updated_at`, `active_since` | Authoritative membership, checked by `FamilyAccessPolicy`. A Profile has at most one `ACTIVE` row (partial unique index on `user_id`, ADR 0007); inactive rows keep history and support rejoining. `status` is the membership state. `status_text`, `status_emoji` and `status_expires_at` are the F27 quick status, set only by the member and never returned after it expires. |
| `family_invites` | `id PK`, `family_id`, `token_hash UNIQUE`, `expires_at`, `used_at?`, `revoked_at?`, `created_by?`, `claimed_by?`, `created_at` | Single use. Stores only the token hash. Deleting a Profile clears its reference (ADR 0006). |
| `location_shares` | `id PK`, `family_id`, `owner_user_id`, `state (ACTIVE / STOPPED / EXPIRED)`, `visibility_mode (FAMILY / RECIPIENTS)`, `command_id UNIQUE`, `owner_command_id?`, `started_at`, `expires_at`, `revoked_at?`, `last_seq` | Only the owner starts, changes or stops it. `UNIQUE(owner_user_id, owner_command_id)` stops a retry from creating a second share; `command_id` is the older global key, kept until old servers are retired. `last_seq` rejects late samples. |
| `location_share_recipients` | `share_id + recipient_user_id PK` | Who may see a share whose mode is `RECIPIENTS`. |
| `location_samples` | `id PK`, `share_id`, `client_sample_id`, `seq`, `lat`, `lon`, `accuracy_m`, `captured_at`, `received_at`, `battery_pct?` | Read only through an active share the caller may see. `UNIQUE(share_id, client_sample_id)`. Deleted 24 hours after `received_at` (Section 7.5). `battery_pct` is 0–100 (F25). |
| `notifications` | `id PK`, `recipient_id`, `family_id`, `event_type`, `entity_type`, `entity_id`, `parent_id?`, `actor_id?`, `count`, `latest_at`, `read_at?`, `created_at`, `dedup_key?`, `updated_at`, `deleted_at?` | Only the recipient reads it. `UNIQUE(recipient_id, dedup_key)`; group chat rows collapse into one (see [notification-port.md](../contracts/notification-port.md)). |
| `conversations` | `id PK`, `family_id`, `type (GROUP / DIRECT)`, `group_family_id? UNIQUE`, `direct_pair_key?`, `created_at` | One group chat per Family. `UNIQUE(family_id, direct_pair_key)` keeps one open direct chat per pair. A check constraint ties each type to its key. |
| `conversation_members` | `conversation_id + user_id PK`, `joined_at`, `left_at?` | Group access also needs active Family membership. `left_at` records leaving or removal. |
| `messages` | `id PK`, `conversation_id`, `sender_id`, `client_message_id`, `type (TEXT / PHOTO / LOCATION / HELP)`, `body?`, `media_id?`, `location_snapshot?`, `created_at`, `deleted_at?`, `updated_at` | `UNIQUE(sender_id, client_message_id)`: a retry stores one message. The sender comes from the JWT. `location_snapshot` is one point in time, never a live share. A photo used by a message cannot be deleted (`ON DELETE RESTRICT`). |
| `media_objects` | `id PK`, `family_id`, `uploader_id`, `storage_path`, `mime_type`, `size_bytes`, `created_at` | The file is in private storage with no public URL. Who may read it depends on what it is attached to (ADR 0011). Photos attached to nothing are deleted after 24 hours (ADR 0009). |
| `moments` | `id PK`, `family_id`, `author_id`, `request_id`, `caption?`, `place_label?`, `lat?`, `lon?`, `moment_at`, `created_at`, `updated_at`, `deleted_at?` | Visible to the Family only; the place is opt-in. `UNIQUE(author_id, request_id)`. |
| `moment_media` | `id PK`, `moment_id`, `media_id`, `sort_order` | `UNIQUE(moment_id, media_id)`. The use case checks that every photo belongs to the same Family as the Moment. |
| `moment_comments` | `id PK`, `moment_id`, `author_id`, `client_comment_id?`, `body`, `created_at`, `updated_at`, `deleted_at?` | Only the author edits or deletes it. `UNIQUE(author_id, client_comment_id)`; the key is null for older app builds. |
| `moment_reactions` | `moment_id + user_id PK`, `type (LIKE / LOVE / HAHA / WOW / SAD)`, `created_at`, `updated_at` | One reaction per member per Moment. |
| `saved_places` | `id PK`, `family_id`, `created_by`, `name`, `description?`, `lat`, `lon`, `radius`, `visibility (PRIVATE / SHARED)`, `created_at`, `deleted_at?` | A private place is visible only to its creator. |
| `checkins` | `id PK`, `family_id`, `user_id`, `place_id`, `request_id`, `type (IN / OUT)`, `source (MANUAL)`, `verification (VERIFIED / UNVERIFIED)`, `private`, `created_at` | `UNIQUE(family_id, user_id, request_id)`. The server decides the verification from the submitted fix; the row stores no coordinates. |

**Count:** 26 tables, without Prisma's own `_prisma_migrations`.

**Sync columns:** `updated_at` on `family_members`, `messages`, `moments` and `notifications` is the cursor of the `.../changes` routes. Database triggers set it, so its value never depends on the caller (see [sync.md](../contracts/sync.md)).

**Planned but not built:** the `audit_events` table. It is future work (Section 16).

## 7.3. Room schema (app)

Database version 7, in `core/cache/FamilyConnectDatabase.kt`.

| Entity | Purpose | Handling |
|---|---|---|
| `cached_profile` | Which Profile the cache belongs to | Another Profile never sees the previous one's data |
| `cached_families` | The caller's Family and role | Fresh for 5 minutes |
| `cached_family_members` | Members with their role and quick status | Fresh for 5 minutes; deleted when the server answers `404` for the Family |
| `cached_conversations` | Group conversations | Fresh for 5 minutes |
| `cached_messages` | Fetched messages | Key `conversationId + clientMessageId`, so a sent message replaces its own pending copy; fresh for 1 minute |
| `cached_moments` | The fetched feed | Fresh for 2 minutes |
| `sync_metadata` | Last fetch time and next cursor per source | Never used to claim that the app was online all the time |
| `moment_drafts` | The unfinished Moment (photos, caption) | A location is never shared from a draft without a new confirmation |
| `message_drafts` | Unsent text per conversation | Deleted when empty |
| `sync_outbox` | Commands waiting to be sent: messages, photos, help messages, Moments, and the two halves of "Arrived" | Primary key is the idempotency key; states `QUEUED / SENDING / SENT / FAILED`, attempt count, last error, and the Profile that created the command |

The state of the running location share is not in Room. It is in a DataStore file that is excluded from backups (`core/location/ActiveShareStore.kt`): stopping takes effect on the phone at once and is confirmed with the server later.

## 7.4. Contracts of the important APIs

The full contract is [openapi.json](../contracts/openapi.json): 64 operations with every field and status code, exported on 24 December 2026 from the code of `v1.0.0-rc5` (commit `04980847`), the version that runs in production. To export it again: `bun run build`, then `node dist/export-openapi.js <output.json>` in `api/`, with any value in `JWT_SECRET`.

The table below explains the most important operations. Paths are shown without the version prefix. The real path is `/v1` plus the listed path (see [Section 6.7](06-api-versioning.md)).

| Endpoint | Caller | Input | Invariant |
|---|---|---|---|
| `POST /auth/register` | Unauthenticated client | `email`, `password`, `displayName` | Creates a Profile and returns `201` with `{ id }`. Duplicate email returns `409 EMAIL_ALREADY_EXISTS`. |
| `POST /auth/login` | Unauthenticated client | `email`, `password` | Starts an Auth Session and returns `200` with `{ accessToken, refreshToken, expiresIn }`. Invalid credentials return `401 UNAUTHORIZED`. |
| `POST /auth/refresh` | Refresh token holder | `refreshToken` | Rotates the refresh token and returns `200` with `{ accessToken, refreshToken, expiresIn }`. Invalid, expired, rotated, or revoked tokens return `401 UNAUTHORIZED`. |
| `POST /auth/logout` | Refresh token holder | `refreshToken` | Ends that Auth Session and returns `204` with an empty body. A well-formed request also returns `204` if the token matches no session or the session has already ended. |
| `GET /me` | Profile with an active Auth Session | — | Returns `200` with the caller's `{ id, email, displayName }`. |
| `PATCH /me` | Profile with an active Auth Session | `displayName` | Updates the caller's display name and returns `200` with the updated `{ id, email, displayName }`. |
| `POST /families` | Profile with an active Auth Session | `name`, `requestId` (UUID) | Returns `201 { id, name }` for creation or `200 { id, name }` for a valid retry. Creates the Family, active `OWNER` membership and request record in one transaction. A new request from a Profile with an active Family returns `409 ALREADY_IN_FAMILY` and creates nothing. |
| `GET /families` | Profile with an active Auth Session | — | Returns `200` with an array of zero or one `{ id, name, role }` item for the caller's active Family. An empty result is `[]`. |
| `GET /families/:id` | Active Family Member (`OWNER` or `MEMBER`) | Family `id` (UUID) | Returns `200` with `{ id, name }`. Missing or invalid credentials return `401`. A malformed UUID from an authenticated caller returns `400`. |
| `GET /families/:id/members` | Active Family Member (`OWNER` or `MEMBER`) | Family `id` (UUID) | Returns `200` with an array of active members as `{ userId, displayName, role, statusText, statusEmoji, statusExpiresAt }` (quick-status fields null when unset or expired). Missing Family or absent/inactive membership returns `404 NOT_FOUND`. |
| `POST /families/:id/invites` | Owner | `ttl?` (60–3600 seconds, 900 by default) | Returns `201 { token, expiresAt }`. Only the hash of the token is stored |
| `GET /families/:id/invites` and `POST /families/:id/invites/:inviteId/revoke` | Owner | — | List and revoke invites that are still open |
| `POST /families/:id/leave` | Active Family Member | `requestId`, `transferToUserId?` | An Owner transfers ownership first. The member's shares in the Family stop in the same transaction |
| `POST /families/:id/dissolve` | Owner | `requestId` | Deletes the Family; photo files are removed by a retried task |
| `DELETE /families/:id/members/:userId` | Owner | `requestId` | Removes another member; access ends at once |
| `POST /invites/claim` | Authenticated Profile | `{ token }` | Atomically creates or reactivates a Family Membership and marks the Family Invite used. Returns `201` on join and `200` on a matching retry with an active membership, both as `{ id, name, role }`. A Profile with another active Family receives `409 ALREADY_IN_FAMILY`, and the invite remains unused. |
| `POST /invites/preview` | Auth user | token | Returns family name, inviter and expiry only for a valid invite; token in the body, never logged; rate limited |
| `POST /shares` | User | familyId, recipients, expiry, commandId | Only shares the caller's own location. A new share requires a valid future expiry, and the server stores the requested time. |
| `PUT /shares/:id/location` | Share owner | sampleId, lat/lon, accuracy, capturedAt, seq, `batteryPct?` | Reject revoked/expired, dedup + monotonic update; `batteryPct` outside 0–100 is rejected |
| `POST /shares/:id/stop` | Share owner | — | Idempotent revoke, stops granting access to the active sample |
| `GET /families/:id/locations` | Family member | familyId | The server filters per-user permission; it never returns everything and filters on the client |
| `POST /families/:id/moments` | Family member | payload, media refs, requestId | Only posts into a permitted family, idempotent |
| `POST /families/:id/media` | Active Family Member | One photo | Checks the image, strips EXIF and GPS, and stores it privately |
| `GET /media/:id` | Whoever may read what the photo is attached to | — | See [ADR 0011](../adr/0011-chat-photo-attachment-access.md) |
| `PUT /moments/:id/reaction` | Active Family Member | `type` | Sets or changes the caller's one reaction |
| `POST /moments/:id/comments` | Active Family Member | `body`, `clientCommentId?` | A retry with the same key stores one comment |
| `POST /conversations/:id/messages` | Conversation member | `clientMessageId`, `type?`, `body?`, `mediaId?`, `location?` | One logical message is inserted only once |
| `GET .../changes` (members, messages, moments, notifications) | Reader of that list | cursor | Changed rows and deletions since the cursor; see [sync.md](../contracts/sync.md) |
| `POST /families/:id/places` | Active Family Member | name, description?, lat, lon, radius, visibility | Map coordinates suffice. Returns 409 for the same case-insensitive trimmed name and coordinates within the same audience. |
| `GET /families/:id/places` and `GET /families/:id/places/:placeId` | Active Family Member | — | Only shared places and the caller's private places. |
| `PATCH /families/:id/places/:placeId` and `DELETE /families/:id/places/:placeId` | Active creator | Partial place input on PATCH | Only the creator can change or delete a place. |
| `POST /families/:id/checkins` | Active Family Member | placeId, IN/OUT type, MANUAL source, requestId, lat?, lon?, accuracy? | Returns 201 for a new action and 200 with the stored event for a replay in the same family by the same caller. Distinct request IDs represent distinct actions. Verification is computed by the server. |
| `GET /families/:id/checkins` | Active Family Member | cursor?, limit? | Newest first. Events created at a private place are visible only to their author. If a shared place becomes private, other authors keep access to their own events with `placeId: null`, including on replay. |
| `PATCH /shares/:id` | Share owner | visibility/recipients | Revokes access immediately on the server |
| `PUT /families/:id/members/me/status` | Family member | `text`, `emoji?`, `ttlSeconds` | Sets only the caller's own status; the server computes `status_expires_at` |
| `DELETE /families/:id/members/me/status` | Family member | — | Idempotent clear of the caller's own status |

The family locations response reports `serverTime` and includes `shareId`, `status`, `expiresAt` and `freshness` per visible share. The caller can see their own shares, including shares with selected recipients. Other members see shares according to their audience. A share is `EXPIRED` at or after `expiresAt` unless already `STOPPED`. Both ended states return `SHARING_OFF` with null location sample fields. A visible active share takes precedence over ended shares from the same member. Updates to expired or stopped shares return `410 GONE`.

The four Auth routes (`W1-N3`) accept JSON request bodies. Invalid input returns `400 VALIDATION_FAILED` using the standard `{ code, message }` envelope. Register and login trim the email and convert it to lowercase. Register requires a trimmed `displayName` of 1–60 characters and a `password` of 15–128 Unicode code points. Passwords may include spaces and Unicode characters, and spaces are preserved.

An Auth Session expires 30 days after login. Refresh preserves that deadline. The access token lasts at most 900 seconds and expires by the session deadline. The `expiresIn` field reports its actual lifetime in seconds from issuance. Refresh and logout use the refresh token in the body, including when the access token has expired.

The server encodes 32 cryptographically random bytes as an unpadded Base64URL refresh token and stores its SHA-256 hash. Android treats the value as opaque and sends it unchanged. A missing or malformed token returns `400 VALIDATION_FAILED` for both routes. An unknown token with a valid format returns `401 UNAUTHORIZED` on refresh and `204` on logout.

Each refresh token can be exchanged successfully once. Android replaces the stored pair after a successful refresh. A retry with the old token returns `401 UNAUTHORIZED` and leaves the current token valid. If Android missed the original response, it clears the stored pair and shows sign-in.

A rotated refresh token still identifies its own Auth Session for logout. Once logout succeeds, the server immediately rejects that session's access and refresh credentials. See [ADR 0004](../adr/0004-end-auth-session-on-logout.md).

The Profile routes (`W1-N7`) select the Profile ID from the verified access JWT and require an active Auth Session. Missing, invalid or revoked credentials return `401 UNAUTHORIZED`. Both routes follow the standard minimum-version check.

`PATCH /me` requires a JSON body with a `displayName` that satisfies the registration rules, including trimming and accepting 1–60 characters after trimming. Missing or invalid names return `400 VALIDATION_FAILED`. Extra body fields such as `id` and `email` are stripped by the standard validation pipe. Only the display name is written. If two sessions update the same Profile, the last successful write determines the current name. Retrying the same name produces the same Profile state.

For `GET /families/:id` (`W1-N5`), the use case calls the Family module's `FamilyAccessPolicy` with the Profile ID from the verified JWT. A single query both checks for `ACTIVE` membership and reads the Family summary. An absent Family, absent membership or `INACTIVE` membership all return `404` with `{"code":"NOT_FOUND","message":"Not found"}`. The E2E regression test reads the same Family with the same JWT before and after changing the test membership to `INACTIVE`, and verifies the transition from `200` to that `404` response.

For W1-N6, Android generates a new `requestId` for each confirmed create action and reuses it on retry. The server trims the name and requires 1–60 characters after trimming. Invalid input returns `400 VALIDATION_FAILED`. Different create requests may use the same Family name. The creation key is scoped to the authenticated Profile, independent of its Auth Session.

For a retry, the original creator must still have an active membership in the Family. A transferred Owner who remains an active Member can still retry. If the Family has been deleted or the caller's membership is absent or inactive, return `404 NOT_FOUND` before comparing the name. With an active membership, a name different from the original normalized name returns `409 REQUEST_ID_CONFLICT`. A new request from a Profile with another active Family returns `409 ALREADY_IN_FAMILY`. A valid retry performs no write. See [ADR 0005](../adr/0005-keep-family-creation-keys-after-dissolution.md) and [ADR 0007](../adr/0007-one-active-family-membership-per-profile.md).

The Family list reports the caller's role in its one active Family, when present. The member list reports each active member's role and puts the Family Owner first, then other active members by join time. The member response's `userId` is the member's Profile ID. It also carries the member's quick status (F27), null when unset or past `status_expires_at`.

Family create, invite claim and future leave/remove writes lock the Profile row before reading or changing active membership. The partial unique index is the final race guard. A migration checks for duplicate ACTIVE memberships and stops before creating the index if any exist. It never chooses a Family or deactivates existing rows automatically. Rejoining an inactive row clears `status_text`, `status_emoji` and `status_expires_at`, assigns the `MEMBER` role and consumes the invite in the same transaction.

The W1-N6 routes use the standard error envelope and Android minimum-version check. Missing, invalid or revoked credentials return `401 UNAUTHORIZED`. An authenticated caller supplying a malformed Family ID to the member endpoint receives `400 VALIDATION_FAILED`.

**Architecture note:** there is no RLS. Authorization lives entirely in the NestJS layer (use case + `FamilyAccessPolicy`, see [Section 6.6](06-technical-architecture.md)), so every location/moment/chat query must filter by membership in code, and every endpoint needs a cross-family test. Sensitive business writes run inside a Prisma transaction. Secrets (JWT secret, database URL) live only on the server and never go into the APK. Even if a UUID leaks, data that does not belong to the caller's family must still be unreadable.

## 7.5. Privacy and retention

- Coordinates are sensitive data: **never create a public bucket, a public location feed or an open endpoint**.
- `location_samples` are **deleted 24 hours after the server received them**, by a job that runs every 30 seconds and is covered by tests ([ADR 0009](../adr/0009-location-retention-and-orphan-media-cleanup.md)). The same job marks shares past their end time as `EXPIRED`.
- A photo attached to no Moment or message is deleted after 24 hours by a second job. Photos of a soft-deleted Moment are kept, but only their uploader can still open them.
- When a share is stopped or expired, the server refuses reads of its location at once; older samples follow the 24-hour rule.
- Location-tagged posts are **published on purpose by the user** and are separate from the GPS-sharing history.
- Turning sharing off or leaving the group cannot withdraw screenshots or data already read earlier on other devices.
- Before a public release: add account/family deletion policy, consent handling, children's data rights, Google Play Data Safety and photo/location protection.

### Issue #49 privacy contract additions

- `GET /me/privacy` returns active ShareSessions with `id`, `familyId`, state, audience, `startedAt`, `expiresAt`, current viewers (`userId`, `displayName`) and `updatedAt`. It returns no email, coordinates or view history.
- `POST /me/sharing/stop-all` accepts `commandId` and atomically revokes all sessions owned by the Profile at first execution. It returns `204` for first execution and valid retries, including when there are no active sessions.
- `POST /me/deletion-requests` accepts `requestId` scoped to the Profile, stores one pending request per Profile and returns the existing request on a valid retry. The MVP payload has no mutable request content and the endpoint does not delete data.
- These routes require an active Auth Session and use the Profile ID from the verified JWT. Revoke routes remain available to supported clients when the minimum app version guard rejects ordinary business routes.
- Data Deletion Requests use `PENDING` and `RESOLVED`. Manual processing resolves them. Each Profile has at most one pending request. A retry of an existing request ID returns the original request even after resolution. A new request ID may create a request after resolution.
- Keep Stop All Sharing command IDs, their results and Data Deletion Request records until their Profile is deleted. Concurrent submissions that receive an existing pending request must retain the mapping needed for later retries of their request IDs.
- Stop All Sharing immediately blocks reads of revoked samples. Stored samples follow the existing retention policy. Viewer display names come from current Profile records at read time.
