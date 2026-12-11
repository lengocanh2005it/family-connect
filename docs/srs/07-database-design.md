# 07. Database Design v1 (Proposal)

> **Note:** This is a logical schema used to divide modules and settle the API. It is **not a SQL migration that has been run**. Table and column names may change after the proof of concept. Location data must have short retention; the MVP does not build a permanent tracking history.

## 7.1. ERD overview

```mermaid
erDiagram
    profiles ||--o{ family_members : membership_history
    profiles ||--o{ auth_sessions : starts
    auth_sessions ||--o{ refresh_tokens : issues
    families ||--o{ family_members : has
    profiles ||--o{ family_create_requests : submits
    families |o--o{ family_create_requests : records
    families ||--o{ family_invites : has
    families ||--o{ saved_places : has
    profiles ||--o{ location_shares : owns
    families ||--o{ location_shares : scoped_to
    location_shares ||--o{ location_samples : receives
    profiles ||--o{ checkins : creates
    saved_places ||--o{ checkins : at
    families ||--o{ moments : contains
    profiles ||--o{ moments : authors
    families ||--o{ media_objects : stores
    profiles ||--o{ media_objects : uploads
    moments ||--o{ moment_media : has
    media_objects ||--o{ moment_media : attached_in
    moments ||--o{ moment_comments : has
    moments ||--o{ moment_reactions : has
    families ||--o{ conversations : has
    conversations ||--o{ conversation_members : includes
    conversations ||--o{ messages : contains
    profiles ||--o{ messages : sends
    profiles ||--o{ notifications : receives
```

## 7.2. Data dictionary: main tables

| Table | Key / main fields | Security / business rules |
|---|---|---|
| `profiles` | `id PK`, `email UNIQUE`, `password_hash` (argon2), `display_name`, `avatar_path`, `created_at` | Only the account owner can update; the hash is never returned by the API |
| `auth_sessions` | `id PK`, Profile FK, expiry and end timestamps | One independent session per login with a fixed expiry. Logout ends only the matching session. |
| `refresh_tokens` | `id PK`, Auth Session FK, `token_hash UNIQUE`, rotation and creation timestamps | Store only hashes. A rotated token can still identify its session for logout. |
| `families` | `id PK`, `name`, `created_at` | Owner is the family member with the `OWNER` role |
| `family_create_requests` | Profile ID + request ID (composite key), original normalized name, nullable Family FK | Records one creation per Profile and request. The Family reference clears on deletion. The used key survives until its Profile is deleted. |
| `family_members` | `family_id + user_id PK`, `role (OWNER / MEMBER)`, `joined_at`, `status (ACTIVE / INACTIVE)`, `status_text?`, `status_emoji?`, `status_expires_at?` | Authoritative membership, checked by the use case (`FamilyAccessPolicy`). A Profile has at most one row with `status = ACTIVE`, enforced by a partial unique index on `user_id`; inactive rows preserve history and support rejoin. `status` is the membership state; `status_*` is the F27 quick status, set only by the member, never returned after `status_expires_at` |
| `family_invites` | `id PK`, `family_id`, `token_hash UNIQUE`, `expires_at`, `used_at`, `revoked_at`, `created_by?`, `claimed_by?`, `created_at` | Single-use Family Invite. Stores the canonical token hash. Profile deletion clears the corresponding Profile reference. |
| `location_shares` | `id`, `family_id`, `owner_user_id`, `state`, `started_at`, `expires_at`, `revoked_at`, `visibility_mode` | Only the owner turns it on/off; recipients must be permission-checked |
| `location_share_recipients` | `share_id + recipient_user_id PK` | Needed when sharing with a subset of the family |
| `location_samples` | `id`, `share_id`, `client_sample_id`, `seq`, `lat`, `lon`, `accuracy_m`, `captured_at`, `received_at`, `battery_pct?` | Read through an active share + recipients; short retention. `battery_pct` is optional, 0–100 (F25) |
| `saved_places` | `id`, `family_id`, `created_by`, `name`, `description?`, `lat`, `lon`, `radius`, `visibility`, `created_at`, `deleted_at?` | Private/shared visibility |
| `checkins` | `id`, `family_id`, `user_id`, `place_id`, `request_id`, `type`, `source`, `verification`, `private`, `created_at` | Manual source. Verification reflects server-evaluated proximity. |
| `moments` | `id`, `family_id`, `author_id`, `caption`, `place_label?`, `lat?`, `lon?`, `moment_at`, `created_at`, `deleted_at` | Visible to the group only; geo is opt-in |
| `media_objects` | `id PK`, `family_id`, `uploader_id`, `storage_path`, `mime_type`, `size_bytes`, `created_at` | Private storage on a local volume (no static/public path). Reads require active membership (#32: family membership; #42/#51: conversation membership for chat attachments). Orphan cleanup must preserve media referenced only by chat; hard-delete cascades only remove DB rows, so delete flows must also remove files on the volume. |
| `moment_media` | `id PK`, `moment_id`, `media_id`, `sort_order`, `UNIQUE(moment_id, media_id)` | Join table linking `moments` and `media_objects`. The two FKs verify existence independently; #33 must validate in the same transaction that every attached `media_object` belongs to the moment's `family_id` and cover cross-family attachment rejection in an E2E test. |
| `moment_comments` | `id`, `moment_id`, `author_id`, `body`, `created_at`, `deleted_at` | Only the author edits/deletes their own comment |
| `moment_reactions` | `moment_id + user_id PK`, `reaction_type`, `created_at` | One reaction per user per post, per the business rule |
| `conversations` | `id`, `family_id`, `type (GROUP/DIRECT)`, `created_at`, `direct_pair_key?` | One group chat per family; a unique DIRECT pair where applicable |
| `conversation_members` | `conversation_id + user_id PK`, `joined_at`, `left_at` | Message reads follow active membership |
| `messages` | `id`, `conversation_id`, `sender_id`, `client_message_id`, `type`, `body?`, `attachment_path?`, `location_snapshot?`, `created_at`, `deleted_at` | UNIQUE(sender_id, client_message_id); the sender cannot be spoofed |
| `notifications` | `id`, `recipient_id`, `family_id`, `event_type`, `entity_type`, `entity_id`, `parent_id?`, `actor_id?`, `count`, `latest_at`, `read_at`, `created_at`, `dedup_key?` | Only the recipient reads; UNIQUE(recipient_id, dedup_key) dedups per (recipient, event type, entity); group chat rows collapse in place (see `docs/contracts/notification-port.md`) |
| `audit_events` | `id`, `family_id`, `actor_id`, `action`, `metadata`, `created_at` | Never store coordinates or raw location tokens in the audit log |

**Count:** 19 planned business tables (including refresh tokens, recipients, audit and conversation membership). It is not mandatory to implement every table before a complete vertical flow exists; tables can be simplified where reasonable, but access control must never be traded away.

## 7.3. Minimal Room schema

| Entity | Purpose | Handling |
|---|---|---|
| `cached_family_members` | The most recent list of family members | Purge after leave/kick/logout once the app receives the update |
| `cached_messages` | Fetched messages + local state | Merge by server ID / clientMessageId |
| `cached_moments` | The fetched feed | Paginated, with TTL/lastFetchedAt |
| `moment_drafts` | Draft photo/caption | Never share a location automatically without confirmation |
| `sync_outbox` | Commands waiting to be sent | Idempotency key, attempt_count, backoff, error |
| `local_share_state` | Sharing state on the device | Stop locally at once, reconcile with the server after reconnecting |
| `sync_metadata` | Sync checkpoint per source | Never infer that the app was online continuously |

## 7.4. Contracts of the important APIs

Paths are shown without the version prefix. The real path is `/v1` plus the listed path (see [Section 6.7](06-api-versioning.md)).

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
| `POST /families/:id/invites` | Owner | ttl | Random token, short lifetime, permission verified |
| `POST /invites/claim` | Authenticated Profile | `{ token }` | Atomically creates or reactivates a Family Membership and marks the Family Invite used. Returns `201` on join and `200` on a matching retry with an active membership, both as `{ id, name, role }`. A Profile with another active Family receives `409 ALREADY_IN_FAMILY`, and the invite remains unused. |
| `POST /invites/preview` | Auth user | token | Returns family name, inviter and expiry only for a valid invite; token in the body, never logged; rate limited |
| `POST /shares` | User | familyId, recipients, expiry, commandId | Only shares the caller's own location. A new share requires a valid future expiry, and the server stores the requested time. |
| `PUT /shares/:id/location` | Share owner | sampleId, lat/lon, accuracy, capturedAt, seq, `batteryPct?` | Reject revoked/expired, dedup + monotonic update; `batteryPct` outside 0–100 is rejected |
| `POST /shares/:id/stop` | Share owner | — | Idempotent revoke, stops granting access to the active sample |
| `GET /families/:id/locations` | Family member | familyId | The server filters per-user permission; it never returns everything and filters on the client |
| `POST /families/:id/moments` | Family member | payload, media refs, requestId | Only posts into a permitted family, idempotent |
| `POST /conversations/:id/messages` | Conversation member | clientMessageId, payload | One logical message is inserted only once |
| `POST /families/:id/places` | Active Family Member | name, description?, lat, lon, radius, visibility | Map coordinates suffice. Returns 409 for the same case-insensitive trimmed name and coordinates within the same audience. |
| `GET /families/:id/places` and `GET /families/:id/places/:placeId` | Active Family Member | — | Only shared places and the caller's private places. |
| `PATCH /families/:id/places/:placeId` and `DELETE /families/:id/places/:placeId` | Active creator | Partial place input on PATCH | Only the creator can change or delete a place. |
| `POST /families/:id/checkins` | Active Family Member | placeId, IN/OUT type, MANUAL source, requestId, lat?, lon?, accuracy? | Returns 201 for a new action and 200 with the stored event for a replay in the same family by the same caller. Distinct request IDs represent distinct actions. Verification is computed by the server. |
| `GET /families/:id/checkins` | Active Family Member | cursor?, limit? | Newest first. Events created at a private place are visible only to their author. If a shared place becomes private, other authors keep access to their own events with `placeId: null`, including on replay. |
| `PATCH /shares/:id` | Share owner | visibility/recipients | Revokes access immediately on the server |
| `PUT /families/:id/members/me/status` | Family member | text, emoji?, ttl | Sets only the caller's own status; the server computes `status_expires_at` |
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

**Architecture note:** there is no RLS. Authorization lives entirely in the NestJS layer (use case + `FamilyAccessPolicy`, see [Section 6.6](06-technical-architecture.md)), so every location/moment/chat query must filter by membership in code, and every endpoint needs a cross-family test. Sensitive business writes run inside a Prisma transaction. Secrets (JWT secret, DB URL, Firebase key) live only on the server and never go into the APK. Even if a UUID leaks, data that does not belong to the caller's family must still be unreadable.

## 7.5. Privacy and retention

- Coordinates are sensitive data: **never create a public bucket, a public location feed or an open endpoint**.
- `location_samples`: the suggestion for the MVP is to **keep only the most recent few samples / delete after 24 hours**; this must be done by a server job and tested, not merely written down as a policy.
- When OFF/revoked: block queries for the active location immediately on the backend; the policy for older data must be consistent with retention.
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
