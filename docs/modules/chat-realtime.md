# Module walkthrough: chat, real-time hints, notifications and the test harness

- **Task:** W4-B1 (issue #59). Owner: Văn Bảo. Input to the report chapters of W5-B2.
- **Specs:** F16–F19 in [`04-specs-communication.md`](../srs/04-specs-communication.md); architecture in [`06-technical-architecture.md`](../srs/06-technical-architecture.md) (6.2, 6.6); tests in [`12-test-plan.md`](../srs/12-test-plan.md) (T12, T13, 12.2).
- **Status on 1 Dec 2026:** most of the code below is in open pull requests. Anything not yet on `main` is marked *(in review: #N)*. Paths are under `api/` unless stated otherwise.

| Stack | Pull requests (base first) | Head branch |
|---|---|---|
| Chat (F16, F17) | #78 contract → #112 schema → #122 group + send → #123 history → #134 direct messages | `feat/w2b3-dm-backend` |
| Real-time hints | #120 contract → #126 hub → #127 gateway → #128 logout and expiry | `feat/w2b2-ws-token-expiry` |
| Notifications (F19) | #116 port + table → #121 inbox API | `feat/w3b1-notifications-api` |
| Test harness | #111 e2e harness → #114 route security suite; #117 idempotency audit; #118 OpenAPI compatibility CI | several |

On `main` today: the WebSocket spike (#77, [ADR 0003](../adr/0003-websocket-hints-on-fastify-esm.md)), Auth Sessions ([ADR 0004](../adr/0004-end-auth-session-on-logout.md)) and `FamilyAccessPolicy` (#84), which this module builds on.

## 1. Purpose and scope

The module gives a family a private place to talk and a way to learn that something changed:

- **Family group chat (F16, P0).** One conversation per family, text messages, history newest first, safe retries.
- **Direct messages (F17, P1).** Exactly one conversation per pair of members in a family, even if both open it at once.
- **Real-time hints.** A WebSocket that tells a connected device "something changed, go and look". It carries ids only; the device refetches over REST.
- **Activity inbox (F19, P1).** Notification rows written by other modules through a port, with group chat messages collapsed into one row per conversation.
- **Test harness.** The shared e2e tooling and the security suite every module uses.

Out of scope here: photo and location messages (F18, W2-B4, not started), push notifications when the app is killed (FCM is optional, F19), cursor sync (W3-B6), and the Android chat, inbox and socket clients (#130, #131, #132, #133, W3-B3).

## 2. Module boundaries and ports

Every module has four layers: `domain`, `application`, `infrastructure`, `presentation`. Dependencies point inward, and `eslint-plugin-boundaries` in `eslint.config.mjs` fails the build on a wrong-way import. A module calls another module only through an exported **application** class (a port or a use case), never through its infrastructure.

```mermaid
flowchart LR
  subgraph chat["chat (F16, F17)"]
    CC[ChatController] --> CU["SendMessage / ListMessages /<br/>OpenDirectConversation use cases"]
    CU --> CAP[ConversationAccessPolicy]
    CU --> CR[["ChatRepository (port)"]]
    PCR[PrismaChatRepository] -.implements.-> CR
  end
  subgraph family["family (on main)"]
    FAP[FamilyAccessPolicy]
    LMF[ListMyFamiliesUseCase]
  end
  subgraph realtime["realtime"]
    GW[HintsGateway] --> CSU[ConnectSocketUseCase]
    CSU --> HUB[RealtimeHub]
    HUB -.implements.-> HP[["HintPublisher /<br/>FamilyRoomEviction /<br/>SessionDisconnector (ports)"]]
    CSU --> AFM[["ActiveFamilyMemberships (port)"]]
    CSU --> CM[["ConversationMemberships (port)"]]
    ADP[JwtWsAdapter]
  end
  subgraph auth["auth"]
    LO[LogoutUseCase]
    VAT[["AccessTokenVerifier (port)"]]
  end
  subgraph notifications["notifications (F19)"]
    NC[NotificationsController] --> IU[Inbox use cases]
    NP[["NotificationPort"]]
    NS[NotificationService] -.implements.-> NP
  end
  CAP --> FAP
  CU --> FAP
  AFM -. FamilyModuleMemberships .-> LMF
  ADP --> VAT
  LO --> HP
  CU -. planned .-> HP
  CU -. planned .-> NP
```

| Caller | Callee (port) | Why | Status |
|---|---|---|---|
| chat use cases | `FamilyAccessPolicy.getFamilyForActiveMember` | Membership check inside the use case | *(in review: #122, #134)* |
| `JwtWsAdapter` (realtime) | `AccessTokenVerifier` (auth) | Same token and session check as HTTP | *(in review: #128)* |
| `FamilyModuleMemberships` (realtime) | `ListMyFamiliesUseCase` (family) | Rooms for active families only | *(in review: #127)* |
| `LogoutUseCase` (auth) | `SessionDisconnector` (realtime) | Close sockets of an ended session | *(in review: #128)* |
| family revocation (W2-N5) | `FamilyRoomEviction` (realtime) | Leave the family room at once | Port ready *(in review: #126)*; call site belongs to W2-N5 |
| chat, moments, family | `HintPublisher` (realtime) | Publish id-only hints after commit | Port ready; callers not wired yet |
| chat, moments, family, check-in | `NotificationPort` (notifications) | Write inbox rows | Port ready *(in review: #116)*; callers not wired yet |

`RealtimeHubModule` is `@Global()` (`src/modules/realtime/realtime-hub.module.ts`), so `auth` and `family` can inject its ports without importing `RealtimeModule`, which itself imports `FamilyModule`. This avoids a module cycle.

Key files:

- Chat: `src/modules/chat/application/chat.use-cases.ts`, `direct-conversation.use-cases.ts`, `chat.repository.ts`; `src/modules/chat/infrastructure/prisma-chat.repository.ts`; `src/modules/chat/presentation/chat.controller.ts`; `src/modules/chat/domain/direct-pair-key.ts`, `message-cursor.ts`.
- Real time: `src/modules/realtime/application/{hint.ts, hint-publisher.ts, realtime-hub.ts, connect-socket.use-case.ts, realtime-memberships.ts}`; `src/modules/realtime/presentation/{hints.gateway.ts, jwt-ws.adapter.ts}`; contract `docs/contracts/realtime-hints.md` *(in review: #120)*.
- Notifications: `src/modules/notifications/application/{notification.port.ts, notification.service.ts, inbox.use-cases.ts}`; `src/modules/notifications/infrastructure/{prisma-notification.repository.ts, prisma-notification-inbox.repository.ts}`; contract `docs/contracts/notification-port.md` *(in review: #116, #121)*.

### REST and WebSocket surface

| Route | Purpose |
|---|---|
| `GET /v1/families/:id/conversations/group` | Get or create the family group |
| `POST /v1/families/:id/conversations/direct` `{ userId }` | Get or create the DM with another member |
| `GET /v1/families/:id/conversations/direct` | The caller's DMs in that family |
| `POST /v1/conversations/:id/messages` `{ clientMessageId, body }` | Send text (1–4000 chars), idempotent |
| `GET /v1/conversations/:id/messages?cursor&limit` | History, newest first, `limit` 1–100, opaque cursor |
| `GET /v1/notifications?cursor&limit` | Inbox, newest first |
| `GET /v1/notifications/unread-count` | Badge count |
| `POST /v1/notifications/:id/read`, `POST /v1/notifications/read-all` | Mark read (idempotent, `204`) |
| `wss://…/v1/realtime` | Server-to-client hints; `Authorization: Bearer` header on the upgrade |

## 3. Data model

```mermaid
erDiagram
  families ||--o{ conversations : has
  conversations ||--o{ conversation_members : has
  profiles ||--o{ conversation_members : joins
  conversations ||--o{ messages : contains
  profiles ||--o{ messages : sends
  profiles ||--o{ notifications : receives
  families ||--o{ notifications : scopes
  conversations {
    uuid id PK
    uuid family_id FK
    enum type "GROUP | DIRECT"
    uuid group_family_id "UNIQUE, = family_id for GROUP"
    text direct_pair_key "UNIQUE with family_id"
  }
  conversation_members {
    uuid conversation_id PK
    uuid user_id PK
    timestamptz left_at "null = active participant"
  }
  messages {
    uuid id PK
    uuid sender_id FK
    uuid client_message_id "UNIQUE with sender_id"
    enum type "TEXT | PHOTO | LOCATION"
    text body
    timestamptz created_at "precision 3"
  }
  notifications {
    uuid id PK
    uuid recipient_id FK
    enum event_type
    uuid entity_id
    uuid parent_id
    int count
    timestamptz latest_at
    timestamptz read_at
    text dedup_key "UNIQUE with recipient_id"
  }
```

Migrations: `prisma/migrations/20261201_chat_init/migration.sql` *(in review: #112)* and `prisma/migrations/20261201_notification_init/migration.sql` *(in review: #116)*.

Each invariant is enforced by the database, not only by code, so it holds under concurrency:

| Invariant | Constraint | Spec |
|---|---|---|
| One group conversation per family | `UNIQUE(group_family_id)` plus `CHECK (type = 'GROUP' AND group_family_id = family_id AND direct_pair_key IS NULL) OR (type = 'DIRECT' AND group_family_id IS NULL AND direct_pair_key IS NOT NULL)` (hand-written, Prisma cannot model `CHECK`) | F16 |
| One DM per pair per family | `UNIQUE(family_id, direct_pair_key)`, where `direct_pair_key = sorted(lower(a), lower(b)).join(":")` (`domain/direct-pair-key.ts`), so (a, b) and (b, a) give the same key | F17 |
| A retried send stores one message | `UNIQUE(sender_id, client_message_id)` | T13 |
| A text message has a body | `CHECK (type <> 'TEXT' OR body IS NOT NULL)` | F16 |
| One inbox row per (recipient, event, entity) | `UNIQUE(recipient_id, dedup_key)`, `dedup_key = "<event_type>:<entity_id>"` | F19 |
| One *unread* group row per recipient per conversation | Same index; reading a `GROUP_MESSAGES` row sets its `dedup_key` to `NULL` (Postgres allows many `NULL`s), so the next message starts a new row | F19 |

Other choices: `messages.created_at` is `timestamptz(3)` so a cursor built from a JavaScript `Date` (millisecond precision) compares exactly; the index `(conversation_id, created_at DESC, id DESC)` serves history pages; `notifications(recipient_id, latest_at DESC, id DESC)` serves the inbox. Group access follows active family membership, so a group has no `conversation_members` rows; DMs do, and `left_at` closes a DM for one participant.

## 4. Key flows

### 4.1 Send a message idempotently (F16, T13)

The client generates `clientMessageId` (UUID) once per message and reuses it on every retry. The sender is always the JWT caller; the DTO has no sender field and unknown fields are stripped.

```mermaid
sequenceDiagram
  autonumber
  participant A as Android (sender)
  participant C as ChatController
  participant U as SendMessageUseCase
  participant P as ConversationAccessPolicy
  participant R as PrismaChatRepository
  participant DB as PostgreSQL
  A->>C: POST /v1/conversations/{id}/messages {clientMessageId, body}
  C->>U: execute(callerId from JWT, ...)
  U->>P: requireMember(callerId, conversationId)
  P->>R: findConversation(id)
  P->>P: FamilyAccessPolicy: active member of conversation.familyId?
  P->>R: DIRECT only: isActiveParticipant?
  alt not found / not a member
    P-->>A: 404 NOT_FOUND (same body for both)
  end
  U->>R: insertMessageOnce(...)
  R->>DB: INSERT ... ON CONFLICT (sender_id, client_message_id) DO NOTHING
  R->>DB: SELECT by (sender_id, client_message_id)
  R-->>U: stored row (new or existing)
  alt stored.conversationId or body differs
    U-->>A: 409 CLIENT_MESSAGE_ID_REUSED
  else same message
    U-->>A: 201 MessageResponse (same server id on every retry)
  end
  Note over U: Planned: HintPublisher.publishToConversation(message.created)<br/>and NotificationPort.notify(DM_RECEIVED / GROUP_MESSAGES)
```

`createMany({ skipDuplicates: true })` compiles to `INSERT … ON CONFLICT DO NOTHING`. A concurrent duplicate waits for the winner's commit and then inserts nothing; the following read returns the winner's row. No transaction or lock is held in application code.

### 4.2 Get-or-create under concurrency (group and DM)

The same insert-then-read pattern gives one group per family and one DM per pair, even when both users tap at the same moment.

```mermaid
sequenceDiagram
  autonumber
  participant X as User X
  participant Y as User Y
  participant U as OpenDirectConversationUseCase
  participant DB as PostgreSQL
  par both open the DM at once
    X->>U: POST /families/{f}/conversations/direct {userId: Y}
  and
    Y->>U: POST /families/{f}/conversations/direct {userId: X}
  end
  U->>U: reject self (400), then FamilyAccessPolicy for caller AND peer (404 if either is not active)
  U->>DB: INSERT conversation (f, pairKey) ON CONFLICT DO NOTHING
  Note over DB: UNIQUE(family_id, direct_pair_key):<br/>the second insert waits, then does nothing
  U->>DB: SELECT by (f, pairKey)
  U->>DB: INSERT both members ON CONFLICT DO NOTHING, then clear left_at
  U-->>X: 200 {id: C}
  U-->>Y: 200 {id: C}
```

The group uses `UNIQUE(group_family_id)` the same way (`findOrCreateGroup`). Tests: `test/chat.e2e-spec.ts` "creates one group conversation per family, even on concurrent first access" and `test/chat-direct.e2e-spec.ts` "gives both users one conversation when they open it at the same time".

### 4.3 WebSocket handshake, rooms and hint → REST refetch

```mermaid
sequenceDiagram
  autonumber
  participant A as Android
  participant AD as JwtWsAdapter (verifyClient)
  participant V as AccessTokenVerifier
  participant G as HintsGateway
  participant S as ConnectSocketUseCase
  participant H as RealtimeHub
  participant M as Another module
  A->>AD: HTTP upgrade /v1/realtime, Authorization: Bearer JWT
  AD->>V: authenticate(header)
  alt bad, expired token or ended Auth Session
    AD-->>A: HTTP 401, no socket opens
  end
  AD->>G: handleConnection(identity: userId, sessionId, expiresAt)
  G->>G: setTimeout(close 4001 "Token expired", expiresAt - now)
  G->>S: execute(socket, userId, sessionId)
  S->>H: register(socket) (before loading rooms)
  S->>S: load active family ids and conversation ids (ports)
  S->>H: join(family:F, conversation:C, ...) (skips evicted rooms)
  S-->>A: {"event":"ready"}
  A->>A: refetch over REST after ready
  M->>H: publishToFamily / publishToConversation / publishToProfiles(typed hint)
  H->>H: toWireHint: copy listed id fields only, each must be a UUID
  H-->>A: {"event":"hint","data":{"type":"message.created","conversationId":...}}
  A->>A: GET /v1/conversations/{id}/messages (REST is the source of truth)
```

Rooms: `family:<id>` (active memberships), `conversation:<id>`, and a per-profile index for `location.updated` and `notification.created`, which go only to named recipients. The client never subscribes; the server decides the rooms at connect time. Close codes: `4001` token expired or session ended, `1011` rooms could not load, `1008` no identity (adapter missing), `1001` server restart.

### 4.4 Eviction on revocation and logout

```mermaid
sequenceDiagram
  autonumber
  participant O as Owner / member
  participant F as Family revocation use case (W2-N5)
  participant L as LogoutUseCase
  participant H as RealtimeHub
  participant B as B's open sockets
  O->>F: remove B from family F
  F->>F: commit: membership INACTIVE
  F->>H: FamilyRoomEviction.evictFromFamily(B, F)
  H->>H: remove every socket of B from family:F, remember F as evicted
  Note over B: socket stays open, receives nothing more for F.<br/>REST for F now returns 404
  B->>L: POST /v1/auth/logout (or another device logs out this session)
  L->>L: endSession(refresh token hash) returns sessionId
  L->>H: SessionDisconnector.disconnectSession(sessionId)
  H-->>B: close 4001 "Session ended" (other sessions of B stay open)
```

The `evicted` set covers a race: if the eviction lands while a socket is still loading its rooms, `join` skips that family, so the socket cannot re-enter it (unit test in `realtime-hub.spec.ts`, *in review: #126*).

### 4.5 Notification write and group collapse (F19)

```mermaid
sequenceDiagram
  autonumber
  participant Ch as chat (caller)
  participant N as NotificationService
  participant DB as PostgreSQL
  participant B as Recipient B
  Ch->>N: notify({type: GROUP_MESSAGES, familyId, actorId: A, entityId: conversation})
  N->>DB: INSERT ... SELECT FROM family_members WHERE ACTIVE AND user_id <> actor<br/>ON CONFLICT (recipient_id, dedup_key) DO UPDATE count = count + 1, latest_at = GREATEST(...)
  Note over DB: 5 messages: one unread row per recipient, count = 5
  B->>DB: GET /v1/notifications ("5 new messages")
  B->>Ch: open the chat
  Ch->>N: conversationOpened(B, conversation)
  N->>DB: UPDATE SET read_at = now, dedup_key = NULL (GROUP_MESSAGES only)
  Ch->>N: next message: notify(...)
  N->>DB: no conflict on dedup_key: a new row with count = 1
```

Other event types (`MEMBER_JOINED`, `COMMENT_ADDED`, `CHECKIN_CREATED`, `DM_RECEIVED`) use `ON CONFLICT DO NOTHING`, so a replayed event leaves one row. One SQL statement writes all recipients, and the recipient list is filtered by the `family_members` join, so a caller cannot notify the actor or an outsider even by mistake. `entityDeleted(id)` removes rows whose entity or parent was deleted, so the inbox never points at a missing object.

## 5. Security model

| Rule | Where it is enforced | Test |
|---|---|---|
| **Outsider gets `404`, same body as "does not exist".** | `ConversationAccessPolicy.requireMember` throws one `NotFoundError` for a missing conversation, a foreign family, an inactive member and a DM non-participant. `OpenDirectConversationUseCase` checks caller **and** peer with the same error. Inbox: `MarkNotificationReadUseCase` answers `404` for someone else's row. | `chat.e2e-spec.ts` "hides every chat route from a user of another family", "answers an unknown conversation exactly like a hidden one"; `chat-direct.e2e-spec.ts` "hides DMs from a user of another family"; `notifications.e2e-spec.ts` "returns 404 when another user … marks someone's notification" |
| **Membership is checked in the use case, not in a guard.** | Use cases call `FamilyAccessPolicy` (family module's application port). `JwtAuthGuard` only authenticates. The check runs on every request, so revocation applies at once. | `chat.e2e-spec.ts` "hides the chat from a member once their membership is inactive"; `chat-direct.e2e-spec.ts` "closes a DM to a participant whose membership becomes inactive", "… who left it" |
| **No forged sender.** | `SendMessageDto` has no sender; `senderId` comes from the JWT. | `chat.e2e-spec.ts` "ignores a forged sender and uses the caller from the token" |
| **Inbox is scoped to recipient and active membership.** | `visibleTo()` in `prisma-notification-inbox.repository.ts`: `recipient_id = caller` and an `ACTIVE` membership in the row's family. | `notifications.e2e-spec.ts` "hides notifications once the recipient left the family" |
| **Hints carry ids only.** | `toWireHint` (`realtime/application/hint.ts`) copies only the fields listed per type and rejects any value that is not a UUID, so text, coordinates or names cannot reach the wire even through a cast. | `hint.spec.ts`; `realtime-rooms.e2e-spec.ts` "delivers a family hint to an active member, with ids only" |
| **Token in header, checked before the upgrade.** | `JwtWsAdapter` in `ws`'s `verifyClient`; HS256 only; a refused upgrade is plain `401`. Token never in the query string (proxy logs). | `realtime.e2e-spec.ts`; `realtime-rooms.e2e-spec.ts` "refuses the upgrade when the Auth Session has ended" |
| **A socket never outlives its token or session.** | Gateway timer closes with `4001` at `expiresAt` (access token ≤ 900 s); `LogoutUseCase` → `disconnectSession`. | `realtime-rooms.e2e-spec.ts` "closes the socket with 4001 when the access token expires", "… when its Auth Session is logged out" |
| **Revoked member hears nothing more.** | `evictFromFamily` + `evicted` set. | `realtime-rooms.e2e-spec.ts` "stops delivering a family's hints to every socket of an evicted member" |

Code that `AGENTS.md` lists as security-critical (membership check, idempotency, WebSocket rooms, token handling) still needs a line-by-line read by a second person in each of these PRs.

## 6. Testing strategy

Three levels, following 6.6 of the architecture:

1. **Unit tests** (`bun run test`): use cases with in-memory fakes and a fixed `Clock`, no database. Examples: `chat.use-cases.spec.ts`, `direct-conversation.use-cases.spec.ts`, `realtime-hub.spec.ts`, `notification.service.spec.ts`, `inbox.use-cases.spec.ts`.
2. **Integration tests** (`bun run test:integration`): the Prisma repository or the raw schema against real PostgreSQL. `test/chat-schema.integration-spec.ts` proves each constraint of Section 3 by inserting a violating row; `test/notifications.integration-spec.ts` proves concurrent dedup and concurrent collapse (five parallel messages → one row, `count = 5`).
3. **End-to-end tests** (`bun run test:e2e`): the real `AppModule` on a random port, real HTTP and real WebSockets, real PostgreSQL (a `postgres:16` service in `.github/workflows/api.yml`).

### 6.1 Shared harness *(in review: #111)*

`test/support/` gives every module the same tools:

- `startTestApp()` boots the app exactly like `main.ts` (Fastify, `configureApp`, `useRealtimeAdapter`), with a random `JWT_SECRET` and optional provider overrides (for example a fixed `Clock`).
- `resetDatabase()` truncates every table listed in `pg_tables` except `_prisma_migrations`, so new tables are covered without editing the harness. It runs `beforeEach` through `setupFilesAfterEnv`; suites run with `maxWorkers: 1` because they share one database.
- Fixtures `createUser`, `createFamily` (insert through Prisma; one shared argon2 hash for speed), `loginAs` (the real login API), and `expectOutsider404` (status **and** body equal `{ code: "NOT_FOUND", message: "Not found" }`).
- `test/harness.e2e-spec.ts` tests the harness itself, including that `expectOutsider404` fails when a response leaks the resource.

### 6.2 Route-coverage security suite *(in review: #114)*

`test/route-security.e2e-spec.ts` records every route Fastify actually mounts (an `onRoute` hook) and compares it with a `ROUTES` table. A route missing from the table, or a stale entry, fails CI. Each sensitive route gets four tests: the built path matches the pattern; an active member of family A is **not** refused (a control, so a wrong path cannot make the outsider test pass by accident); a family-B user gets the outsider `404`; a guessed id gets the same `404`. Exempt routes need a written reason; stubs are `pending` and run as `it.failing`, so they turn red when implemented. Chat and notification routes join the table when their PRs merge (the suite will fail until they do, by design).

### 6.3 "A security test must be able to fail"

For each rule, the author removed the check once and confirmed the test went red, then restored it (from the PR bodies):

| PR | Rule broken on purpose | Result |
|---|---|---|
| #122 | Removed the `FamilyAccessPolicy` call in `ConversationAccessPolicy` | Outsider and inactive-member e2e tests red |
| #134 | Skipped `isActiveParticipant` | Third-member and `left_at` e2e tests red |
| #126 | Removed the `evicted` guard, or the room removal in `evictFromFamily` | 2 unit tests red |
| #128 | Removed the `disconnectSession` call in `LogoutUseCase` | e2e and unit test red |
| #116 | Dropped the `ACTIVE` filter and the `count + 1` | 2 integration tests red |
| #121 | Removed `recipient_id` from the inbox scope | 2 e2e tests red |
| #114 | Removed membership filters in the family and location repositories; added an unlisted route | Every sensitive route went red at least once; registry test red |

A reviewer still has to repeat this once per PR (`AGENTS.md`, Security).

### 6.4 Idempotency tests *(in review: #117)*

`docs/contracts/idempotency.md` lists every mutating endpoint with its natural key, scope and replay behaviour. Chat follows rule 1 (a client-chosen key under a unique constraint, scoped to its owner). Tests: T13 "stores one message for the same clientMessageId sent twice", "stores one row when duplicates race", "answers 409 when a clientMessageId is reused with another body"; notifications "dedups concurrent replays of one event to one row". The audit also found a real bug outside chat: with the `@prisma/adapter-pg` driver, Prisma 7 does not fill `meta.target` on a unique violation, so racing `POST /shares` returned `500`. Chat avoids that class of bug because it never inspects the error: `ON CONFLICT DO NOTHING` + read.

### 6.5 Contract compatibility *(in review: #118)*

`.github/workflows/api-contract.yml` exports the OpenAPI document of the PR and of its base with the same script (`api/scripts/export-openapi.ts`) and runs `oasdiff breaking` (fails on `ERR`). A deliberate break needs the `breaking-change-approved` label. This protects the Kotlin DTOs of the Android app, which must match OpenAPI. The WebSocket contract cannot be expressed in OpenAPI, so it lives in `docs/contracts/realtime-hints.md` and clients must ignore unknown events, types and fields.

## 7. Design decisions and trade-offs

| Decision | Alternative rejected | Why | Source |
|---|---|---|---|
| WebSocket **hints + REST refetch**, not message payloads over the socket | Push full messages | One read path (REST) with one authorization check; hints may be lost, duplicated or reordered without harm; nothing sensitive on the socket | [ADR 0003](../adr/0003-websocket-hints-on-fastify-esm.md), `realtime-hints.md` (#120) |
| `@nestjs/websockets` + `ws` with a custom adapter that checks the JWT in `verifyClient` | Polling fallback; check in `handleConnection` | Spike proved it works on Fastify + ESM; refusing before the upgrade means no socket ever opens for a bad token | ADR 0003, #77 |
| Rooms fixed at connect; `ready` frame | Client-side subscribe | The server alone decides what a socket hears; `ready` closes the gap between `open` and room join | #120, #127 |
| Idempotency by natural key + unique index + `ON CONFLICT DO NOTHING` | Generic `Idempotency-Key` table; catch the unique error | No extra state; correct under races; independent of Prisma's error shape | #122, #117 |
| `409` when a `clientMessageId` is reused with another body or conversation | Silently return the old message | A reused key with different content is a client bug and must be visible | #78, #122 |
| DM pair unique **per family** | Globally unique pair | Access always checks the conversation's own family; two people in two families get one DM in each | #112 (decision to confirm) |
| Reopening a DM clears `left_at` for both | Keep a left user out forever | A re-invited member gets the old thread back; revisit if W2-N5 wants removal to hide old DMs | #134 (decision to confirm) |
| Group access follows family membership (no `conversation_members` rows) | Copy every member into the group | Revocation needs one write, not two that can drift | #112, #122 |
| Opaque keyset cursor `(created_at, id)` | Offset pagination | Stable while new messages arrive; `timestamptz(3)` makes it exact | #123 |
| Collapse group messages with `ON CONFLICT DO UPDATE` and release the key on read | Count unread messages at read time | One row per conversation, updated in place, as F19 requires; one statement, safe under concurrency | #116, #121 |
| In-memory `RealtimeHub` | Redis pub/sub | The MVP runs one API instance; fewer moving parts | #126 |
| `RealtimeHubModule` is global | Import `RealtimeModule` everywhere | Avoids a module cycle (realtime → family → realtime) | #126 |

## 8. Known limits and future work

1. **Mid-handshake logout gap.** A logout that lands between the session check in `verifyClient` and `hub.register` leaves that socket open until its token expires. It is bounded by the access-token lifetime (at most 15 minutes) through the expiry timer (#128). A fix would re-check the session after `register`.
2. **Hints and notifications are not yet emitted by chat.** The Swagger text of `POST /conversations/:id/messages` already promises a hint. `ConversationMemberships` is a stub (`NoConversationMemberships`), so no socket joins a conversation room yet; the adapter must also return the group conversation of each active family, because groups have no `conversation_members` rows. Chat must call `HintPublisher.publishToConversation`, `NotificationPort.notify` (`DM_RECEIVED`, `GROUP_MESSAGES`) and `conversationOpened` when history is read. `NotificationService` does not yet publish `notification.created`.
3. **Revocation call sites.** `FamilyRoomEviction` exists, but the family revocation use case (W2-N5) must call it after commit, and must set `left_at` on DMs.
4. **Rooms are fixed at connect.** A family joined later is heard only after a reconnect.
5. **Rate limiting.** No limit on login, register or invite claim yet (#124); chat send has none either. Needed before a public deploy.
6. **Single-instance WebSocket.** Rooms live in one process. Scaling out needs sticky sessions plus a shared bus (for example Redis pub/sub or Postgres `LISTEN/NOTIFY`) behind the same `HintPublisher` port; eviction and session disconnect must then broadcast to every instance.
7. **No delivery guarantee.** Hints are lost while the app is offline or killed; there is no FCM push. The client refetches on start, on resume and after every `ready`. If WebSocket is blocked on a network, the planned polling fallback (work plan Section 8, step 9) is the same refetch on a timer; no extra server code is needed because REST is the source of truth.
8. **F18 (photo and location messages)** is not built (W2-B4). The schema already has `type`, `attachment_path` and `location_snapshot` columns.
9. **Size of PRs.** #122, #134 and #121 exceed the 400-line guideline because of tests; the reason is stated in each PR.

## 9. Questions a jury may ask

**Q1. Two phones send the same message at the same time because of a retry. Why is there only one row, and how do you know?**
The client reuses one `clientMessageId` per message. `messages` has `UNIQUE(sender_id, client_message_id)`, and the repository runs `INSERT … ON CONFLICT DO NOTHING` followed by a read by that key. Postgres serialises the two inserts on the unique index: the loser inserts nothing and reads the winner's row, so both requests return `201` with the same server id. The e2e test "stores one row when duplicates race" fires several identical requests in parallel and counts one row. Reusing the key with another body returns `409`, so a client bug cannot silently lose a message.

**Q2. Why does the WebSocket send only ids instead of the message itself?**
So there is a single read path with a single authorization check. Every read goes through REST, where the use case checks active membership on every request. If the socket carried content, a revoked member or a socket in the wrong room could leak data, and a lost frame would lose a message. With hints, a lost, duplicate or late hint is harmless because the client refetches. `toWireHint` enforces the rule in code: only listed fields, each a UUID.

**Q3. A member is removed from the family while their socket is open. What can they still see?**
Nothing new. REST checks membership in the use case on every call, so their next request returns `404`. The revocation use case (W2-N5, still to wire) calls `FamilyRoomEviction.evictFromFamily` after commit. That port removes all their sockets from that family room and remembers the eviction, so a socket that is still loading its rooms cannot rejoin. Logout closes the session's sockets with `4001`; any other ending of the session is caught when the access token expires (at most 15 minutes). The known gap is a logout during the handshake itself, also bounded by token expiry.

**Q4. Why `404` and not `403` for an outsider?**
`403` would confirm that the conversation or family exists, which lets an attacker probe ids. We return the same `404` body for "does not exist" and "not yours", and the tests compare the body, not only the status (`expectOutsider404`). The route-coverage suite makes sure no route is forgotten: a route that is mounted but not in the table fails CI.

**Q5. How do you know your security tests actually test something?**
Three ways. First, each outsider test has a control: an active member must **not** get `404`, so a wrong URL cannot make the outsider test pass by accident. Second, the author of each PR removed the check once and saw the test go red (Section 6.3); a reviewer repeats this. Third, `expectOutsider404` itself has a test that feeds it a leaking response and expects it to fail.
