# Module walkthrough: chat, real-time hints, notifications, sync and the test harness

- **Task:** W4-B1 (issue #59). Owner: Văn Bảo. Input to the report chapters of W5-B2 (#147) and the defense Q&A (#154).
- **Specs:** F16–F19 and F21 in [`04-specs-communication.md`](../srs/04-specs-communication.md); architecture in [`06-technical-architecture.md`](../srs/06-technical-architecture.md) (6.2, 6.6); tests in [`12-test-plan.md`](../srs/12-test-plan.md) (T09, T12, T13, 12.2).
- **Status on 1 Dec 2026:** the code below is complete in open pull requests and runs together, green, on the integration branch `integration/vanbao-all` (a dry run, never merged). *(in review: #N)* is a status note only: it names the PR that has to merge, it does not mean the behaviour is unproven. *(not on `main` yet)* marks work that is not merged; the `PENDING` marker after it names its owner and issue. Paths are under `api/` unless stated otherwise.

| Stack | Pull requests (base first) | Head branch |
|---|---|---|
| Chat (F16, F17) | #78 contract → #112 schema → #122 group + send → #123 history → #134 direct messages | `feat/w2b3-dm-backend` |
| Real-time hints | #120 contract → #126 hub → #127 gateway → #128 logout and expiry | `feat/w2b2-ws-token-expiry` |
| Notifications (F19) | #116 port + table → #121 inbox API | `feat/w3b1-notifications-api` |
| Integration: chat → hints + inbox | #142 (merges the three stacks above and #114) | `feat/chat-realtime-notifications` |
| Cursor sync (F21) and F18 | #144 cursor + triggers → #145 members → #146 messages → #149 notifications → #150 location and photo message types | `feat/w2b4-chat-message-types` |
| Test harness and quality | #111 e2e harness → #114 route security suite; #117 idempotency audit → #156 `COMMAND_ID_CONFLICT`; #118 oasdiff CI; #157 security checklist + `release:check`; #159 / #160 golden contracts; #140 body drain; #129 `JWT_SECRET` length; #152 version exemptions | several |
| Android clients | #130 → #131 → #139 → #141 chat; #132 → #133 inbox; #135 → #136 → #137 → #143 realtime; #151 sync catch-up; #160 → #162 message types | `feat/android-chat-location-messages` |

On `main` today: the WebSocket spike (#77, [ADR 0003](../adr/0003-websocket-hints-on-fastify-esm.md)), Auth Sessions ([ADR 0004](../adr/0004-end-auth-session-on-logout.md)) and `FamilyAccessPolicy` (#84), which this module builds on.

## 1. Purpose and scope

The module gives a family a private place to talk and a way to learn that something changed:

- **Family group chat (F16, P0).** One conversation per family, text messages, history newest first, safe retries.
- **Direct messages (F17, P1).** Exactly one conversation per pair of members in a family, even if both open it at once.
- **Location snapshots in chat (F18, backend).** A one-off point with accuracy and capture time, stored once and never updated *(in review: #150; Android display #162)*.
- **Real-time hints.** A WebSocket that tells a connected device "something changed, go and look". It carries ids only; the device refetches over REST.
- **Activity inbox (F19, P1).** Notification rows written by other modules through a port, with group chat messages collapsed into one row per conversation.
- **Cursor sync (F21).** `.../changes` routes that return what changed after a signed cursor, with tombstones for deleted rows.
- **Test harness.** The shared e2e tooling, the route security suite and the contract checks every module uses.

Out of scope here: photo messages (the contract and port are in #150; the real adapter is *(not on `main` yet)* <!-- PENDING: chat photo messages, API (Văn Bảo, #42); chat photo messages, Android (Văn Bảo, #42) --> on top of private media storage *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32) -->, see Section 8), push notifications when the app is killed (FCM is optional, F19), the Android Room cache and outbox (*(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38); chat outbox (Huy, #39) -->: chat sends go through a Room `sync_outbox` and a WorkManager job that resends with the same `clientMessageId`), and the composer button that sends a location snapshot (*(not on `main` yet)* <!-- PENDING: location snapshot button in chat (Tuấn Anh, #42) -->: one fix, a preview, nothing sent until Send, and a tapped location card centers the map on it). Both use the send contract below unchanged.

## 2. Module boundaries and ports

Every module has four layers: `domain`, `application`, `infrastructure`, `presentation`. Dependencies point inward, and `eslint-plugin-boundaries` in `eslint.config.mjs` fails the build on a wrong-way import. A module calls another module only through an exported **application** class (a port or a use case), never through its infrastructure.

```mermaid
flowchart LR
  subgraph chat["chat (F16–F18)"]
    CC[ChatController] --> CU["SendMessage / ListMessages /<br/>OpenDirectConversation / SyncMessages"]
    CU --> CAP[ConversationAccessPolicy]
    CU --> CR[["ChatRepository (port)"]]
    CU --> MA[["MediaAccess (port; adapter not on main yet)"]]
    PCR[PrismaChatRepository] -.implements.-> CR
    LMC[ListMemberConversationsUseCase]
  end
  subgraph family["family (on main)"]
    FAP[FamilyAccessPolicy]
    LMF[ListMyFamiliesUseCase]
  end
  subgraph realtime["realtime"]
    GW[HintsGateway] --> CSU[ConnectSocketUseCase]
    CSU --> HUB[RealtimeHub]
    HUB -.implements.-> HP[["HintPublisher / ConversationRooms /<br/>FamilyRoomEviction / SessionDisconnector"]]
    CSU --> AFM[["ActiveFamilyMemberships (port)"]]
    CSU --> CM[["ConversationMemberships (port)"]]
    ADP[JwtWsAdapter]
  end
  subgraph auth["auth"]
    LO[LogoutUseCase]
    VAT[["AccessTokenVerifier (port)"]]
  end
  subgraph notifications["notifications (F19)"]
    NC[NotificationsController] --> IU[Inbox + sync use cases]
    NP[["NotificationPort"]]
    NS[NotificationService] -.implements.-> NP
  end
  CAP --> FAP
  CU --> FAP
  AFM -. FamilyModuleMemberships .-> LMF
  CM -. ChatModuleConversationMemberships .-> LMC
  ADP --> VAT
  LO --> HP
  CU -->|after commit| HP
  CU -->|same transaction| NP
  NS -->|notification.created, after commit| HP
```

| Caller | Callee (port) | Why | Status |
|---|---|---|---|
| chat use cases | `FamilyAccessPolicy.getFamilyForActiveMember` | Membership check inside the use case | *(in review: #122, #134)* |
| `SendMessageUseCase` | `HintPublisher.publishToConversation` | `message.created` after commit, new messages only | *(in review: #142)* |
| `SendMessageUseCase` | `NotificationPort.notify` | `GROUP_MESSAGES` / `DM_RECEIVED` in the message's transaction | *(in review: #142)* |
| `ListMessagesUseCase` (first page) | `NotificationPort.conversationOpened` | Reading the newest page releases the collapsed row | *(in review: #142)* |
| group and DM get-or-create | `ConversationRooms.joinConversation` | Sockets already connected hear a new conversation | *(in review: #142)* |
| `NotificationService` | `HintPublisher.publishToProfiles` | `notification.created` to each recipient, after commit | *(in review: #142)* |
| `SendMessageUseCase` (PHOTO) | `MediaAccess.assertAttachable` | Media must be the sender's own upload to the conversation's family | Port and reject-all stand-in *(in review: #150)*; real adapter `MediaModuleAccess` over the media module's exported `MediaAttachments.isOwnedBy` *(not on `main` yet)* <!-- PENDING: chat photo messages, API (Văn Bảo, #42); private photo storage (Tuấn Anh, #32) --> |
| `GET /v1/media/:id` (media) | `AttachmentAccess` registered by chat (`ChatAttachmentAccess`) | A chat photo is readable only by someone who may read a conversation it was sent in | *(not on `main` yet)* <!-- PENDING: chat photo messages, API (Văn Bảo, #42) -->; media defines the port and registry, chat registers in `onModuleInit`, so media never imports chat |
| `JwtWsAdapter` (realtime) | `AccessTokenVerifier` (auth) | Same token and session check as HTTP | *(in review: #128)* |
| `FamilyModuleMemberships` (realtime) | `ListMyFamiliesUseCase` (family) | Rooms for active families only | *(in review: #127)* |
| `ChatModuleConversationMemberships` (realtime) | `ListMemberConversationsUseCase` (chat) | Group chat of every active family plus DMs not left | *(in review: #142)* |
| `LogoutUseCase` (auth) | `SessionDisconnector` (realtime) | Close sockets of an ended session | *(in review: #128)* |
| family revocation (W2-N5) | `FamilyRoomEviction` (realtime) | Leave the family and its conversation rooms at once | Port *(in review: #126, #142)*. Called after commit (family cleanup worker) by leave and remove member, on `main` |
| family revocation (W2-N5) | `MembershipRevocationStep` registry (location, chat) | In the same transaction: stop the member's shares, drop them as a recipient, set `left_at` on their conversations | On `main` |
| moments, family, check-in | `HintPublisher`, `NotificationPort` | Hints and inbox rows for their own events | Ports ready. Check-in calls `NotificationPort.notify(CHECKIN_CREATED)` inside its transaction for `SHARED` places only, and has no hint because `realtime-hints.md` has no check-in type *(not on `main` yet)* <!-- PENDING: check-in API (Tuấn Anh, #45) -->. Moments, comments and invite claim left the call as a TODO because their base had no `NotificationPort`; the notifications integration work *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) --> wires them: invite claim sends `MEMBER_JOINED` to every other active member inside the claim transaction, family-scoped (entity = the membership, a UUIDv5 of `familyId:profileId`; `parentId` = family, `actorId` = joiner), plus a `notification.created` hint after commit, and nothing on a replay; a new moment sends `moment.created` to the family room after a real insert; a new comment sends `COMMENT_ADDED` to the moment author only (never for their own comment) in the insert transaction; deleting a comment or a moment calls `entityDeleted`. Reactions *(not on `main` yet)* <!-- PENDING: moment reactions API (Huy, #36) --> send no notification by design: F19 lists no reaction event. |

`RealtimeModule` (`src/modules/realtime/realtime.module.ts`) imports `AuthModule` directly and `FamilyModule`/`ChatModule` via `forwardRef`, and exports the `HintPublisher` and `RealtimeEvictionPort` ports (both bound to `RealtimeHub`); `chat` imports it via `forwardRef` too. The `forwardRef`s break the module cycle.

Key files:

- Chat: `src/modules/chat/application/{chat.use-cases.ts, direct-conversation.use-cases.ts, sync-messages.use-case.ts, chat.repository.ts, media-access.port.ts}`; `src/modules/chat/domain/{direct-pair-key.ts, message-cursor.ts, message-content.ts}`; `src/modules/chat/infrastructure/prisma-chat.repository.ts`; `src/modules/chat/presentation/chat.controller.ts`.
- Real time: `src/modules/realtime/application/{hint.ts, hint-publisher.ts, realtime-hub.ts, connect-socket.use-case.ts, realtime-memberships.ts}`; `src/modules/realtime/presentation/{hints.gateway.ts, jwt-ws.adapter.ts}`; contract `docs/contracts/realtime-hints.md` *(in review: #120, #142)*.
- Notifications: `src/modules/notifications/application/{notification.port.ts, notification.service.ts, inbox.use-cases.ts, sync-notifications.use-case.ts}`; contract `docs/contracts/notification-port.md` *(in review: #116, #121, #149)*.
- Sync: `src/shared/{sync-cursor.ts, sync.dto.ts}`; contract `docs/contracts/sync.md` *(in review: #144)*.
- Android: `app/app/src/main/java/com/familyconnect/app/core/realtime/` (client, backoff, lifecycle, dispatcher), `ui/chat/thread/` (thread, timeline, catch-up), `ui/inbox/`, `ui/messages/`.

### REST and WebSocket surface

| Route | Purpose |
|---|---|
| `GET /v1/families/:id/conversations/group` | Get or create the family group |
| `POST /v1/families/:id/conversations/direct` `{ userId }` | Get or create the DM with another member |
| `GET /v1/families/:id/conversations/direct` | The caller's DMs in that family |
| `POST /v1/conversations/:id/messages` `{ clientMessageId, type?, body?, location?, mediaId? }` | Send `TEXT` (1–4000 chars, the default), `LOCATION` (snapshot) or `PHOTO` (`mediaId` must be the sender's own upload to that family, else `404`; `400` on `main` until media lands, *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32); chat photo messages, API (Văn Bảo, #42) -->); idempotent |
| `GET /v1/conversations/:id/messages?cursor&limit` | History, newest first, `limit` 1–100, opaque cursor |
| `GET /v1/conversations/:id/messages/changes?since&limit` | Sync: changes and tombstones after a signed cursor, `limit` 1–500 |
| `GET /v1/families/:id/members/changes?since&limit` | Sync: member changes (role, rename) and tombstones (left, removed) |
| `GET /v1/notifications?cursor&limit` | Inbox, newest first |
| `GET /v1/notifications/changes?since&limit` | Sync of the caller's own inbox |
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
    jsonb location_snapshot "LOCATION only, immutable"
    text attachment_path "PHOTO media id (adapter not on main yet), returned as mediaId"
    timestamptz created_at "precision 3, database clock"
    timestamptz updated_at "precision 3, database clock"
    timestamptz deleted_at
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
    timestamptz updated_at "database clock"
    timestamptz deleted_at "soft delete"
  }
```

Migrations *(in review)*: `20261201_chat_init` (#112), `20261201_notification_init` (#116), `20261201_notification_sync` (#149) and `20261201_sync_updated_at` (#144, which also adds `family_members.updated_at`). `prisma migrate deploy` applies all nine migrations on a fresh database and `migrate diff` against the schema is empty (integration branch).

Each invariant is enforced by the database, not only by code, so it holds under concurrency:

| Invariant | Constraint | Spec |
|---|---|---|
| One group conversation per family | `UNIQUE(group_family_id)` plus `CHECK (type = 'GROUP' AND group_family_id = family_id AND direct_pair_key IS NULL) OR (type = 'DIRECT' AND group_family_id IS NULL AND direct_pair_key IS NOT NULL)` (hand-written, Prisma cannot model `CHECK`) | F16 |
| One DM per pair per family | `UNIQUE(family_id, direct_pair_key)`, where `direct_pair_key = sorted(lower(a), lower(b)).join(":")` (`domain/direct-pair-key.ts`), so (a, b) and (b, a) give the same key | F17 |
| A retried send stores one message | `UNIQUE(sender_id, client_message_id)` | T13 |
| A text message has a body | `CHECK (type <> 'TEXT' OR body IS NOT NULL)` | F16 |
| One inbox row per (recipient, event, entity) | `UNIQUE(recipient_id, dedup_key)`, `dedup_key = "<event_type>:<entity_id>"` | F19 |
| One *unread* group row per recipient per conversation | Same index; reading a `GROUP_MESSAGES` row sets its `dedup_key` to `NULL` (Postgres allows many `NULL`s), so the next message starts a new row | F19 |
| Sync timestamps come from one clock | `BEFORE INSERT` / `BEFORE UPDATE` triggers stamp `updated_at` (and a message's `created_at`) with `clock_timestamp()`, whatever the API sends | F21 |

Other choices: timestamps are `timestamptz(3)` so a cursor built from a JavaScript `Date` (millisecond precision) compares exactly; the index `(conversation_id, created_at DESC, id DESC)` serves history pages and `(conversation_id, updated_at, id)` serves sync; `notifications(recipient_id, latest_at DESC, id DESC)` serves the inbox. Group access follows active family membership, so a group has no `conversation_members` rows; DMs do, and `left_at` closes a DM for one participant. A trigger on `profiles.display_name` touches the person's memberships, so a rename reaches member sync.

## 4. Key flows

### 4.1 Send a message idempotently (F16, F18, T09, T13)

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
  participant H as RealtimeHub
  A->>C: POST /v1/conversations/{id}/messages {clientMessageId, body | location}
  C->>U: execute(callerId from JWT, ...)
  U->>P: requireMember(callerId, conversationId)
  P->>R: findConversation(id)
  P->>P: FamilyAccessPolicy: active member of conversation.familyId?
  P->>R: DIRECT only: isActiveParticipant?
  alt not found / not a member
    P-->>A: 404 NOT_FOUND (same body for both)
  end
  U->>DB: BEGIN
  U->>R: insertMessageOnce(...)
  R->>DB: INSERT ... ON CONFLICT (sender_id, client_message_id) DO NOTHING
  R->>DB: SELECT by (sender_id, client_message_id)
  alt created
    U->>DB: notification rows (GROUP_MESSAGES collapse or DM_RECEIVED)
  end
  U->>DB: COMMIT
  alt stored message differs (conversation, type, body or snapshot)
    U-->>A: 409 CLIENT_MESSAGE_ID_REUSED
  else same message
    U-->>A: 201 MessageResponse (same server id on every retry)
  end
  U->>H: created only: message.created {conversationId, messageId} after commit
```

`createMany({ skipDuplicates: true })` compiles to `INSERT … ON CONFLICT DO NOTHING`. A concurrent duplicate waits for the winner's commit and then inserts nothing; the following read returns the winner's row. The repository reports `created`, so a replay stores nothing, notifies nobody and publishes nothing. A `LOCATION` snapshot is validated (finite numbers, lat ±90, lon ±180, accuracy ≥ 0, `capturedAt` at most 5 minutes ahead of the server clock) and the repository has no update method, so a snapshot can never change; a retry with other coordinates gets `409` (T09, `chat-message-types.e2e-spec.ts` "never changes a stored snapshot and never starts live tracking").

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
  U->>U: ConversationRooms.joinConversation(C, f, [X, Y])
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
  A->>A: GET /v1/conversations/{id}/messages/changes?since=… (REST is the source of truth)
```

Rooms: `family:<id>` (active memberships), `conversation:<id>` (joined only together with its family room), and a per-profile index for `location.updated` and `notification.created`, which go only to named recipients. The client never subscribes; the server decides the rooms at connect time, and `ConversationRooms` adds a socket to a conversation created later. Close codes: `4001` token expired or session ended, `1011` rooms could not load, `1008` no identity (adapter missing), `1001` server restart.

On Android *(in review: #135–#137, #143)*, `RealtimeClient` sends the token in the header, treats an upgrade `401` or a close `4001` as "refresh once, then reconnect", and reconnects on any other close with backoff (1 s doubling to 60 s, with jitter, reset after 60 s open). `RealtimeLifecycle` keeps the socket open only while the user is signed in and the app is in the foreground, and asks for a full refetch each time both become true. A hint for the open chat triggers a catch-up through `messages/changes` (#151).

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
  H->>H: remove every socket of B from family:F and F's conversation rooms, remember F as evicted
  Note over B: socket stays open, receives nothing more for F.<br/>REST for F now returns 404
  B->>L: POST /v1/auth/logout (or another device logs out this session)
  L->>L: endSession(refresh token hash) returns sessionId
  L->>H: SessionDisconnector.disconnectSession(sessionId)
  H-->>B: close 4001 "Session ended" (other sessions of B stay open)
```

The `evicted` set covers a race: if the eviction lands while a socket is still loading its rooms, `join` skips that family, so the socket cannot re-enter it (unit test in `realtime-hub.spec.ts`, *in review: #126*). Steps 1–3 are *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->: leave and remove member set the membership `INACTIVE`, run the location and chat `MembershipRevocationStep`s in the same transaction, and call `evictFromFamily` through `TransactionRunner.afterCommit`, so a rollback evicts nobody. Its T10 e2e checks that a family hint reaches the Owner's socket but not the removed member's, and removing the eviction turns that test red.

### 4.5 Notification write and group collapse (F19)

```mermaid
sequenceDiagram
  autonumber
  participant Ch as chat (caller)
  participant N as NotificationService
  participant DB as PostgreSQL
  participant H as RealtimeHub
  participant B as Recipient B
  Ch->>N: notify({type: GROUP_MESSAGES, familyId, actorId: A, entityId: conversation}, tx)
  N->>DB: INSERT ... SELECT FROM family_members WHERE ACTIVE AND user_id <> actor<br/>ON CONFLICT (recipient_id, dedup_key) DO UPDATE count = count + 1 ... RETURNING
  N->>H: after commit: notification.created to the returned recipients
  Note over DB: 5 messages: one unread row per recipient, count = 5
  B->>DB: GET /v1/notifications ("5 new messages")
  B->>Ch: GET first page of the chat
  Ch->>N: conversationOpened(B, conversation)
  N->>DB: UPDATE SET read_at = now, dedup_key = NULL (GROUP_MESSAGES only)
  Ch->>N: next message: notify(...)
  N->>DB: no conflict on dedup_key: a new row with count = 1
```

Other event types (`MEMBER_JOINED`, `COMMENT_ADDED`, `CHECKIN_CREATED`, `DM_RECEIVED`) use `ON CONFLICT DO NOTHING`, so a replayed event leaves one row and, through `RETURNING`, sends no hint. One SQL statement writes all recipients, and the recipient list is filtered by the `family_members` join, so a caller cannot notify the actor or an outsider even by mistake. `entityDeleted(id)` soft-deletes rows whose entity or parent was deleted (`deleted_at`, key released), so the inbox never points at a missing object and sync sends a tombstone. `TransactionRunner.afterCommit` makes sure no hint is sent for a write that rolls back.

### 4.6 Cursor sync (F21)

The client keeps one cursor per stream (`members:<familyId>`, `messages:<conversationId>`, `notifications:<recipientId>`) and calls `.../changes?since=<cursor>` while `hasMore`. The cursor is `base64url(payload).base64url(hmac)` with payload `{v, stream, updatedAt, id}`; the HMAC key is derived from `JWT_SECRET`, so an edited cursor or one used on another stream gets `400 SYNC_CURSOR_INVALID`, and the client resyncs from a snapshot. Order is `(updated_at, id)`, so equal timestamps are split by id. The last cursor of a sync stays 5 s behind the **database** clock, so a row stamped just before a read but committed just after it is sent next time (at-least-once). Every route checks membership **before** it decodes the cursor, so an outsider or a removed member gets `404` whatever cursor it sends. Contract: `docs/contracts/sync.md` *(in review: #144)*.

## 5. Security model

| Rule | Where it is enforced | Test |
|---|---|---|
| **Outsider gets `404`, same body as "does not exist".** | `ConversationAccessPolicy.requireMember` throws one `NotFoundError` for a missing conversation, a foreign family, an inactive member and a DM non-participant. `OpenDirectConversationUseCase` checks caller **and** peer with the same error. Inbox: `MarkNotificationReadUseCase` answers `404` for someone else's row. Sync routes check before decoding the cursor. | `chat.e2e-spec.ts` "hides every chat route from a user of another family", "answers an unknown conversation exactly like a hidden one"; `chat-direct.e2e-spec.ts` "hides DMs from a user of another family"; `notifications.e2e-spec.ts` "returns 404 when another user … marks someone's notification"; `sync-messages.e2e-spec.ts` "returns 404 to an outsider and to a removed member"; `chat-message-types.e2e-spec.ts` "hides the conversation from an outsider sending a location" |
| **Membership is checked in the use case, not in a guard.** | Use cases call `FamilyAccessPolicy` (family module's application port). `JwtAuthGuard` only authenticates. The check runs on every request, so revocation applies at once. | `chat.e2e-spec.ts` "hides the chat from a member once their membership is inactive"; `chat-direct.e2e-spec.ts` "closes a DM to a participant whose membership becomes inactive", "… who left it" |
| **Every route is in the security table.** | `route-security.e2e-spec.ts` (#114) compares the mounted routes with `ROUTES`; the chat, sync and notification routes were added in #142, #145, #146 and #149. | Registry test; four cases per sensitive route |
| **No forged sender.** | `SendMessageDto` has no sender; `senderId` comes from the JWT. | `chat.e2e-spec.ts` "ignores a forged sender and uses the caller from the token" (SEC-07 in `docs/testing/security-checklist.md`, #157) |
| **Inbox is scoped to recipient and active membership.** | `visibleTo()` in `prisma-notification-inbox.repository.ts`: `recipient_id = caller` and an `ACTIVE` membership in the row's family. | `notifications.e2e-spec.ts` "hides notifications once the recipient left the family" |
| **Hints carry ids only.** | `toWireHint` (`realtime/application/hint.ts`) copies only the fields listed per type and rejects any value that is not a UUID, so text, coordinates or names cannot reach the wire even through a cast. | `hint.spec.ts`; `realtime-rooms.e2e-spec.ts` "delivers a family hint to an active member, with ids only"; `chat-realtime.e2e-spec.ts` "hints a group message to the members' sockets, never an outsider's" |
| **Token in header, checked before the upgrade.** | `JwtWsAdapter` in `ws`'s `verifyClient`; HS256 only; a refused upgrade is plain `401`. Token never in the query string (proxy logs). `JWT_SECRET` must be at least 32 bytes (#129). | `realtime.e2e-spec.ts`; `realtime-rooms.e2e-spec.ts` "refuses the upgrade when the Auth Session has ended" |
| **A socket never outlives its token or session.** | Gateway timer closes with `4001` at `expiresAt` (access token ≤ 900 s); `LogoutUseCase` → `disconnectSession`. Android refreshes once on `4001` and never treats it as a plain drop (#136). | `realtime-rooms.e2e-spec.ts` "closes the socket with 4001 when the access token expires", "… when its Auth Session is logged out"; `RealtimeClientTest` |
| **Revoked member hears nothing more.** | `evictFromFamily` + `evicted` set, also for that family's conversation rooms. | `realtime-rooms.e2e-spec.ts` "stops delivering a family's hints to every socket of an evicted member" |
| **A sync cursor grants nothing.** | HMAC bound to one stream; membership checked first. | `sync-cursor.spec.ts`; `sync-notifications.e2e-spec.ts` "keeps each user on their own stream" (another user's cursor → `400`) |

Code that `AGENTS.md` lists as security-critical (membership check, idempotency, WebSocket rooms, token handling) still needs a line-by-line read by a second person in each of these PRs.

## 6. Testing strategy

Three levels on the API, following 6.6 of the architecture, plus JVM tests on Android:

1. **Unit tests** (`bun run test`): use cases with in-memory fakes and a fixed `Clock`, no database. Examples: `chat.use-cases.spec.ts`, `direct-conversation.use-cases.spec.ts`, `sync-messages.use-case.spec.ts`, `realtime-hub.spec.ts`, `notification.service.spec.ts`, `inbox.use-cases.spec.ts`, `sync-cursor.spec.ts`.
2. **Integration tests** (`bun run test:integration`): the Prisma repository or the raw schema against real PostgreSQL. `test/chat-schema.integration-spec.ts` proves each constraint of Section 3 by inserting a violating row; `test/notifications.integration-spec.ts` proves concurrent dedup and concurrent collapse (five parallel messages → one row, `count = 5`); `test/sync-*.e2e-spec.ts` cover the sync endpoints end to end, and the database-clock stamps themselves are `BEFORE INSERT` triggers from the migrations in Section 9.1.
3. **End-to-end tests** (`bun run test:e2e`): the real `AppModule` on a random port, real HTTP and real WebSockets, real PostgreSQL (a `postgres:16` service in `.github/workflows/api.yml`).
4. **Android** (`./gradlew :app:testDebugUnitTest`): ViewModels with fake repositories and Turbine, `RealtimeClient` against OkHttp `MockWebServer`, and the golden contract decoding (#160).

### 6.0 Results on CI (30 Nov 2026, UTC)

| Branch (PR) | What it contains | API unit | API e2e | API integration | Android | Run |
|---|---|---|---|---|---|---|
| `integration/vanbao-all` | 44 open PRs merged on `main` | 234 | 202 | 19 | green, 162 `@Test` | [API 46518825908](https://github.com/lengocanh2005it/family-connect/actions/runs/46518825908), [Android 46518825951](https://github.com/lengocanh2005it/family-connect/actions/runs/46518825951) (21:38) |
| `feat/w2b4-chat-message-types` (#150) | chat + realtime + notifications + sync, with the database-clock fix | 230 | 197 | 16 | — | [46521624585](https://github.com/lengocanh2005it/family-connect/actions/runs/46521624585) (21:54) |
| `test/golden-contracts-api` (#159) | #150 + golden contract spec | 230 | 214 | 16 | — | [46521719520](https://github.com/lengocanh2005it/family-connect/actions/runs/46521719520) (21:55) |
| `feat/android-chat-location-messages` (#162) | Android chat stack top | — | — | — | green, 166 `@Test` | [46520951722](https://github.com/lengocanh2005it/family-connect/actions/runs/46520951722) (21:50) |

Gradle does not print a test total, so the Android numbers count `@Test` methods in `app/app/src/test` on that commit. The integration branch was merged before the database-clock fix and before #156, #157, #159, #160 and #162, so the final `main` will have more tests than any one row.

### 6.1 Shared harness *(in review: #111)*

`test/support/` gives every module the same tools:

- `startTestApp()` boots the app exactly like `main.ts` (Fastify, `configureApp`, `useRealtimeAdapter`), with a random 32-byte `JWT_SECRET` and optional provider overrides (for example a fixed `Clock`, or a 0 s sync settle window in `test/support/sync.ts`).
- `resetDatabase()` truncates every table listed in `pg_tables` except `_prisma_migrations`, so new tables are covered without editing the harness. It runs `beforeEach` through `setupFilesAfterEnv`; suites run with `maxWorkers: 1` because they share one database.
- Fixtures `createUser`, `createFamily` (insert through Prisma; one shared argon2 hash for speed), `loginAs` (the real login API), and `expectOutsider404` (status **and** body equal `{ code: "NOT_FOUND", message: "Not found" }`).
- `test/harness.e2e-spec.ts` tests the harness itself, including that `expectOutsider404` fails when a response leaks the resource.

### 6.2 Route-coverage security suite *(in review: #114)*

`test/route-security.e2e-spec.ts` records every route Fastify actually mounts (an `onRoute` hook) and compares it with a `ROUTES` table. A route missing from the table, or a stale entry, fails CI. Each sensitive route gets four tests: the built path matches the pattern; an active member of family A is **not** refused (a control, so a wrong path cannot make the outsider test pass by accident); a family-B user gets the outsider `404`; a guessed id gets the same `404`. Exempt routes need a written reason (the caller's own inbox routes); stubs are `pending` and run as `it.failing`, so they turn red when implemented. Every chat, sync and notification route is in the table (#142, #145, #146, #149). The moments, comments, reactions and invite-revoke routes are added by the notifications integration work *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) -->; `POST /v1/invites/claim` is exempt (no Family id, the token is the grant).

`docs/testing/security-checklist.md` (#157) maps each line of test plan Section 12.2 (`SEC-01` to `SEC-15`) to the tests that prove it, and `security-checklist-doc.e2e-spec.ts` fails CI when a line has no row or a named test file is missing.

### 6.3 "A security test must be able to fail"

For each rule, the author removed the check once and confirmed the test went red, then restored it (from the PR bodies):

| PR | Rule broken on purpose | Result |
|---|---|---|
| #114 | Removed membership filters in the family and location repositories; added an unlisted route | Every sensitive route went red at least once; registry test red |
| #122 | Removed the `FamilyAccessPolicy` call in `ConversationAccessPolicy` | Outsider and inactive-member e2e tests red |
| #134 | Skipped `isActiveParticipant` | Third-member and `left_at` e2e tests red |
| #126 | Removed the `evicted` guard, or the room removal in `evictFromFamily` | 2 unit tests red |
| #127 | Eviction as a no-op; one shared room for all families; dropped `status: "ACTIVE"` from `listForProfile` | One e2e test red each |
| #128 | Removed the `disconnectSession` call in `LogoutUseCase` | e2e and unit test red |
| #116 | Dropped the `ACTIVE` filter and the `count + 1` | 2 integration tests red |
| #121 | Removed `recipient_id` from the inbox scope | 2 e2e tests red |
| #142 | `joinConversation` adding every socket; `listForMember` dropping group chats; `ConversationAccessPolicy` without the family check | Outsider hint test, group hint tests, 2 route-security cases red |
| #149 | Broke the cursor's stream binding; dropped the left-family tombstone | Sync e2e tests red |
| #150 | `requireMember` skipping the family check | New outsider e2e tests and 4 unit tests red |
| #156 | Removed `getFamilyForActiveMember` in the share replay; skipped the body comparison | Membership-loss e2e and three `409` e2e tests red |
| #157 | Owner taken from the body; `ownerUserId !== callerId` dropped; `GetFamilyLocationsUseCase` without the membership check; a deleted checklist row | Each SEC-07 / SEC-09 test and the doc check red |
| #152 | Removed `@SkipMinimumAppVersion` from `refresh` | Version exemption test red |
| #136 | Treated close `4001` as a normal close and ignored a rejected refresh | 3 `RealtimeClientTest` cases red |
| #143 | Removed the conversation filter or the inbox first-page merge | 3 Android tests red |
| #159, #160 | Renamed a golden field (`displayName` → `name`, `body` → `text`), changed a type, added an unmapped file | API golden spec and `GoldenContractTest` red |

A reviewer still has to repeat this once per PR (`AGENTS.md`, Security).

### 6.4 Idempotency tests *(in review: #117, #156)*

`docs/contracts/idempotency.md` lists every mutating endpoint with its natural key, scope and replay behaviour. Chat follows rule 1 (a client-chosen key under a unique constraint, scoped to its owner). Tests: T13 "stores one message for the same clientMessageId sent twice", "stores one row when duplicates race", "answers 409 when a clientMessageId is reused with another body"; T09 "never changes a stored snapshot"; notifications "dedups concurrent replays of one event to one row". The same rule now holds for location shares: a `commandId` replay with another family, expiry or recipient set gets `409 COMMAND_ID_CONFLICT`, and a replay after losing membership gets the outsider `404` (#156). Section 9 tells the bugs the audit found.

### 6.5 Contract compatibility *(in review: #118, #157, #159, #160)*

- **oasdiff.** `.github/workflows/api-contract.yml` exports the OpenAPI document of the PR and of its base with the same script (`api/scripts/export-openapi.ts`) and runs `oasdiff breaking` (fails on `ERR`). A deliberate break needs the `breaking-change-approved` label.
- **Release check.** `bun run release:check <tag|spec.json>` (`api/scripts/release-check.sh`, #157) runs the same `oasdiff breaking` against the previous release and then the security e2e suites, and prints a PASS/FAIL summary for the release PR.
- **Golden contracts (SEC-14).** `contracts/golden/*.json` (25 files: every endpoint the app calls, error envelopes, location messages) are written by the API e2e spec (#159) and decoded on Android by the production DTOs and `Json` (`GoldenContractTest`, #160). A file without a producer, or a DTO field missing from the JSON, fails the test on either side.
- **WebSocket.** The hint contract cannot be expressed in OpenAPI, so it lives in `docs/contracts/realtime-hints.md`, and clients ignore unknown events, types and fields.

## 7. Design decisions and trade-offs

| Decision | Alternative rejected | Why | Source |
|---|---|---|---|
| WebSocket **hints + REST refetch**, not message payloads over the socket | Push full messages | One read path (REST) with one authorization check; hints may be lost, duplicated or reordered without harm; nothing sensitive on the socket | [ADR 0003](../adr/0003-websocket-hints-on-fastify-esm.md), `realtime-hints.md` (#120) |
| `@nestjs/websockets` + `ws` with a custom adapter that checks the JWT in `verifyClient` | Polling fallback; check in `handleConnection` | Spike proved it works on Fastify + ESM; refusing before the upgrade means no socket ever opens for a bad token | ADR 0003, #77 |
| Rooms fixed at connect; `ready` frame | Client-side subscribe | The server alone decides what a socket hears; `ready` closes the gap between `open` and room join | #120, #127 |
| Hint after commit, inbox row inside the transaction | Both after commit; both inside | A rolled-back write must not hint; a failed send must not leave an orphan inbox row | #142 |
| Idempotency by natural key + unique index + `ON CONFLICT DO NOTHING` | Generic `Idempotency-Key` table; catch the unique error | No extra state; correct under races; independent of Prisma's error shape | #122, #117 |
| `409` when a `clientMessageId` is reused with another body, type, snapshot or conversation | Silently return the old message | A reused key with different content is a client bug and must be visible | #78, #122, #150 |
| DM pair unique **per family** | Globally unique pair | Access always checks the conversation's own family; two people in two families get one DM in each | #112 (decision to confirm) |
| Reopening a DM clears `left_at` for both | Keep a left user out forever | A re-invited member gets the old thread back; the planned revocation work keeps this (decision for Ngọc Anh to confirm, #30) | #134 (decision to confirm) |
| Group access follows family membership (no `conversation_members` rows) | Copy every member into the group | Revocation needs one write, not two that can drift | #112, #122 |
| Opaque keyset cursor `(created_at, id)` for history | Offset pagination | Stable while new messages arrive; `timestamptz(3)` makes it exact | #123 |
| Dedicated `.../changes` routes with a signed `(updated_at, id)` cursor | `?since=` on the list routes | Different response shape (`changes` + `tombstones`); a Kotlin DTO must not change with a query parameter | #144 |
| **Database clock** for `updated_at` and a message's `created_at` | Prisma `@default(now())` (API clock) | Cursors are measured on the database clock; mixing clocks lost rows (Section 9.1) | #144, #149 |
| Notifications soft delete | Tombstone table | One `(updated_at, id)` order without a UNION; a purge job can come later | #149 |
| Collapse group messages with `ON CONFLICT DO UPDATE` and release the key on read | Count unread messages at read time | One row per conversation, updated in place, as F19 requires; one statement, safe under concurrency | #116, #121 |
| In-memory `RealtimeHub` | Redis pub/sub | The MVP runs one API instance; fewer moving parts | #126 |
| `RealtimeHubModule` is global | Import `RealtimeModule` everywhere | Avoids a module cycle (realtime → family → realtime) | #126 |

## 8. Known limits and future work

1. **Mid-handshake logout gap.** A logout that lands between the session check in `verifyClient` and `hub.register` leaves that socket open until its token expires. It is bounded by the access-token lifetime (at most 15 minutes) through the expiry timer (#128). A fix would re-check the session after `register`.
2. **Revocation call sites.** Not on `main` yet <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) --> (security-critical, needs her line-by-line review). Planned: `POST /v1/families/:id/leave`, `POST /v1/families/:id/transfer-ownership` and `DELETE /v1/families/:id/members/:userId`. In one transaction the member's `ACTIVE` shares in that family become `STOPPED`, their recipient rows go, and `left_at` is set on their conversations; `evictFromFamily` runs after commit. Each change first locks the family row (`SELECT … FOR UPDATE`), so membership changes in one family run one at a time and exactly one active Owner remains. Until that work merges, the gap pinned by #157's `it.failing` test stays on `main`: a member whose membership becomes `INACTIVE` keeps an active location share until it expires. When #157 and the revocation work meet, that test becomes `it`.
3. **Rooms are fixed at connect for families.** A new conversation reaches connected sockets (`ConversationRooms`), but a family joined later is heard only after a reconnect; the app reconnects on every resume.
4. **Rate limiting.** No limit on login, register or invite claim yet (#124); chat send has none either. Needed before a public deploy.
5. **Single-instance WebSocket.** Rooms live in one process. Scaling out needs sticky sessions plus a shared bus (for example Redis pub/sub or Postgres `LISTEN/NOTIFY`) behind the same `HintPublisher` port; eviction and session disconnect must then broadcast to every instance.
6. **No delivery guarantee.** Hints are lost while the app is offline or killed; there is no FCM push. The client refetches on start, on resume and after every `ready`. If WebSocket is blocked on a network, the planned polling fallback (work plan Section 8, step 9) is the same refetch on a timer; it is not built, and no extra server code is needed because REST is the source of truth.
7. **Photo messages.** Not built on `main`: private media storage *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32) -->, the chat adapter *(not on `main` yet)* <!-- PENDING: chat photo messages, API (Văn Bảo, #42) --> and the Android picker, upload and bubble *(not on `main` yet)* <!-- PENDING: chat photo messages, Android (Văn Bảo, #42) -->. A `PHOTO` may reference only a photo the sender uploaded to the conversation's family (else `404`, nothing stored); the id is stored in `attachment_path` and returned as `mediaId`; a retry with the same `clientMessageId` and `mediaId` returns the stored message, another `mediaId` gets `409`. `GET /v1/media/{id}` serves a chat photo only to someone who may read a conversation it was sent in (a DM: the two participants who have not left). On `main` a `PHOTO` send still returns `400` until media storage and the chat adapter merge.
8. **Android sync cursor in memory.** On the in-review stack (#151) the chat catch-up keeps its cursor for the life of the screen. The Room cache *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) --> persists it in `sync_metadata` (`messages:<conversationId>`), saving each `messages/changes` page and its cursor in one transaction, dropping the cursor on `SYNC_CURSOR_INVALID`, and clearing every table on sign-out.
9. **Notification purge.** Soft-deleted notifications stay in the table; a purge job can come later. A hard family delete (no endpoint yet) would cascade without tombstones; the client clears that family's cache on the members sync `404`.
10. **Size of PRs.** #122, #134, #121, #142, #144, #145 and #149 exceed the 400-line guideline because of tests and migrations; the reason is stated in each PR.

## 9. Lessons: bugs found and fixed

Each of these was found by a test or by the integration branch, not by a user. In each case the fix went into the product code, never into a retry or a skip.

### 9.1 Sync lost rows when the API clock was behind the database clock

- **Symptom.** `sync-messages.e2e-spec.ts` "breaks ties on equal timestamps by id, sending each message once" failed now and then on a laptop, never on CI (integration branch, "Known issue").
- **Cause.** Sync cursors are measured on the database clock (`SyncClock`), but Prisma's `@default(now())` stamped `updated_at` and `created_at` with the API server's clock. When the API host runs behind the database (the colima VM was tens of milliseconds ahead), a new row is stamped *before* a cursor that was already handed out, so that client never receives it. The 5 s settle window hides small skew in production, but not in the e2e suite, which runs with a 0 s window.
- **Fix.** `BEFORE INSERT` triggers stamp `updated_at` (and a message's `created_at`) with `clock_timestamp()` whatever the API sends, for messages, memberships and notifications (`0e43b31`, `ed3795d` in #144; `8c6b42a` in #149). The triggers live in migrations `20261211_family_members_updated_at`, `20261212_chat_messages_updated_at` and `20261212_sync_moments_notifications`; sync behavior is covered end to end by `test/sync-*.e2e-spec.ts`.
- **Lesson.** One ordering key needs one clock. A timestamp used for ordering must come from the same source as the cursor that compares it.

### 9.2 Android treated a `4001` close as a network drop

- **Symptom.** Three `RealtimeClientTest` cases were flaky on CI.
- **Cause.** OkHttp calls `onClosing` on the reader thread; once it answers with `close()`, the writer thread can call `onClosed` while `onClosing` is still running. `onClosed` finished the socket as "not unauthorized", and the `done` guard was a plain field, so the writer could win: the client reconnected with the expired token and never refreshed.
- **Fix** (`76428c7` in #136, merged up to #137, #143 and #151): decide the `4001` outcome before calling `close()`, map `4001` in `onClosed` too, guard `finish` with an `AtomicBoolean`, and mark the listener state `@Volatile`.
- **Lesson.** A flaky concurrency test is a race in the code until proven otherwise.

### 9.3 An oversized upload got a TCP reset instead of `400`

- **Symptom.** The e2e test "maps HTTP parser failures to the Family Invite validation envelope" (a 1 MiB body) failed 5 times in 50 with `write EPIPE` / `ECONNRESET`.
- **Cause.** Fastify rejects a body over `bodyLimit` from `Content-Length` before reading it and closes the connection while the client is still uploading; the unread bytes make the kernel send a reset that can arrive before the response. A phone uploading an oversized body would see the same reset.
- **Fix** (#140): an `onSend` hook drains the unread body (capped at 8 MiB or 5 s) before replying. 0 failures in 50 runs (twice), 0 in 1000 in a tight loop with every core busy; the test is unchanged.

### 9.4 Concurrent `POST /v1/shares` with one `commandId` returned `500`

- **Symptom.** The idempotency audit's race test got `[201, 500, 500, 500]`.
- **Cause.** With the `@prisma/adapter-pg` driver adapter, Prisma 7 does not set `meta.target` on a unique violation (P2002); the index name is under `meta.driverAdapterError.cause.constraint.index`, so the repository did not recognise the duplicate.
- **Fix** (#117): accept both error shapes. Follow-up (#156): a replay with a changed body now gets `409 COMMAND_ID_CONFLICT`, a replay after losing membership gets the outsider `404`, and `POST /v1/shares/:id/stop` validates the id (it returned `500` on a malformed one).
- **Lesson.** Chat never had this bug because it never inspects the database error: `ON CONFLICT DO NOTHING` followed by a read.

### 9.5 Integration-only failures

The integration branch found two more problems that no single PR showed: three e2e suites used a test `JWT_SECRET` shorter than the 32 bytes #129 now requires, and the sync stack had branched off the wrong parent, so the new routes were missing from the route security table. Both were fixed at the source PRs, not on the integration branch.

## 10. Questions a jury may ask

**Q1. Two phones send the same message at the same time because of a retry. Why is there only one row, and how do you know?**
The client reuses one `clientMessageId` per message. `messages` has `UNIQUE(sender_id, client_message_id)`, and the repository runs `INSERT … ON CONFLICT DO NOTHING` followed by a read by that key. Postgres serialises the two inserts on the unique index: the loser inserts nothing and reads the winner's row, so both requests return `201` with the same server id. The e2e test "stores one row when duplicates race" fires several identical requests in parallel and counts one row. Reusing the key with another body returns `409 CLIENT_MESSAGE_ID_REUSED`, so a client bug cannot silently lose a message.

**Q2. Why does the WebSocket send only ids instead of the message itself?**
So there is a single read path with a single authorization check. Every read goes through REST, where the use case checks active membership on every request. If the socket carried content, a revoked member or a socket in the wrong room could leak data, and a lost frame would lose a message. With hints, a lost, duplicate or late hint is harmless because the client refetches. `toWireHint` enforces the rule in code: only listed fields, each a UUID.

**Q3. A member is removed from the family while their socket is open. What can they still see?**
Nothing new. REST checks membership in the use case on every call, so their next request returns `404`. The revocation use case (W2-N5, *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->) stops their shares and sets `left_at` on their conversations in the same transaction, then calls `FamilyRoomEviction.evictFromFamily` after commit. That port removes all their sockets from that family's room and its conversation rooms and remembers the eviction, so a socket that is still loading its rooms cannot rejoin. Logout closes the session's sockets with `4001`; any other ending of the session is caught when the access token expires (at most 15 minutes).

**Q4. Why `404` and not `403` for an outsider?**
`403` would confirm that the conversation or family exists, which lets an attacker probe ids. We return the same `404` body for "does not exist" and "not yours", and the tests compare the body, not only the status (`expectOutsider404`). The route-coverage suite makes sure no route is forgotten: a route that is mounted but not in the table fails CI.

**Q5. How do you know your security tests actually test something?**
Three ways. First, each outsider test has a control: an active member must **not** get `404`, so a wrong URL cannot make the outsider test pass by accident. Second, the author of each PR removed the check once and saw the test go red (Section 6.3); a reviewer repeats this. Third, `expectOutsider404` itself has a test that feeds it a leaking response and expects it to fail.

**Q6. Your sync cursor carries a timestamp. Why can't a client edit it to read more?**
The cursor is signed with an HMAC derived from `JWT_SECRET` and bound to one stream, so an edited cursor or one from another stream gets `400 SYNC_CURSOR_INVALID`. It also grants nothing: every `.../changes` route checks active membership before it even decodes the cursor. The worst a client can do is resync from a snapshot.

**Q7. What was the hardest bug?**
The sync clock (Section 9.1). Rows were stamped with the API server's clock but compared with a cursor measured on the database clock, so on a host running behind the database a new message could fall behind a cursor already sent and never reach that phone. Database triggers now stamp every insert with the database clock, and an integration test sends a wrong timestamp on purpose to prove it.
