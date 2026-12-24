# Module walkthrough: chat, real-time hints, notifications, sync and the test harness

- **Task:** W4-B1 (issue #59). Owner: Văn Bảo. Input to the report (W5, #66) and the defense Q&A (#69).
- **Specs:** F16–F21 and F26 in [`04-specs-communication.md`](../srs/04-specs-communication.md) and [`04-specs-location.md`](../srs/04-specs-location.md); architecture in [`06-technical-architecture.md`](../srs/06-technical-architecture.md) (6.2, 6.6); tests in [`12-test-plan.md`](../srs/12-test-plan.md) (T09, T12, T13, 12.2).
- **Status on 21 Dec 2026:** everything below is on `main` (`8acdb8d8`). Paths are under `api/` unless stated otherwise. Every test named here exists on `main` under that exact name.

| Area | Merged pull requests |
|---|---|
| Chat (F16, F17) | #78 contract, #235 schema, #248 group + send + history (reviewed in #236–#238), #274 direct messages |
| Message types (F18, F20) | #275 `LOCATION`, #320 `HELP`, #328 help inbox row; `PHOTO` by Ngọc Anh in #354 (API, [ADR 0011](../adr/0011-chat-photo-attachment-access.md)) and #355 (Android) |
| Real-time hints | #77 spike ([ADR 0003](../adr/0003-websocket-hints-on-fastify-esm.md)), #239 contract, #280 removal tests, #318 close `4001` on expiry, #322 close `4001` on sign-out |
| Notifications (F19) | #240 port + table, #282 inbox API, #316 chat emits, #321 mark read on open; comments, check-in and member joined by Ngọc Anh in #352 and #353 |
| Cursor sync (F21) | #285 cursor + members, #317 messages, #327 moments and notifications |
| Test harness and quality | #234 e2e harness, #272 route security suite, #279 / #330 idempotency audit, #278 oasdiff, #284 security checklist, #281 golden contracts, #249 body drain, #300 / #329 version exemptions |
| Android | #233 login, #271 / #273 / #291 chat and DMs, #301 / #303 inbox and badge, #302 WebSocket client, #314 refetch on hints, #315 Arrived message (F26), #328 help queue |

## 1. Purpose and scope

The module gives a family a private place to talk and a way to learn that something changed:

- **Family group chat (F16, P0).** One conversation per family, text messages, history newest first, safe retries.
- **Direct messages (F17, P1).** One open conversation per pair of members in a family, even if both open it at once.
- **Message types (F18, F20).** `LOCATION`: a one-off point with accuracy and capture time, stored once and never updated. `PHOTO`: a media id of a photo the sender uploaded to the family. `HELP`: a text, optionally with a location snapshot, sent to the whole family group. A help message asks the family for attention; it is not an emergency service.
- **Real-time hints.** A WebSocket that tells a connected device "something changed, go and look". It carries ids only; the device refetches over REST.
- **Activity inbox (F19, P1).** Notification rows written by other modules through a port, with group chat messages collapsed into one row per conversation.
- **Cursor sync (F21).** `.../changes` routes that return what changed after a cursor, with tombstones for deleted rows.
- **Test harness.** The shared e2e tooling, the route security suite and the contract checks every module uses.

Out of scope here: push notifications when the app is killed (FCM is optional in F19), the Android Room cache and outbox (Huy), the photo picker and upload (Ngọc Anh), and the one-tap Arrived and help screens (Huy). They use the contracts below unchanged.

## 2. Module boundaries and ports

Every module has four layers: `domain`, `application`, `infrastructure`, `presentation`. Dependencies point inward, and `eslint-plugin-boundaries` in `eslint.config.mjs` fails the build on a wrong-way import. A module calls another module only through an exported **application** class (a port, a policy or a use case), never through its infrastructure.

```mermaid
flowchart LR
  subgraph chat["chat (F16–F18, F20)"]
    CC[ChatController] --> CU["SendMessage / ListMessages /<br/>OpenDirectConversation / MarkConversationRead / SyncMessages"]
    CU --> CAP[ConversationAccessPolicy]
    CU --> CR[["ChatRepository"]]
    CU --> MA[["MediaAccess"]]
  end
  subgraph family["family"]
    FAP[FamilyAccessPolicy]
    LMF[ListMyFamiliesUseCase]
    CW[Family cleanup worker]
  end
  subgraph realtime["realtime"]
    GW[HintsGateway] --> HUB[RealtimeHub]
    HUB --> RA[["RealtimeAccess"]]
    MRA[ModuleRealtimeAccess] -.implements.-> RA
    ADP[JwtWsAdapter]
  end
  subgraph auth["auth"]
    VAT[["AccessTokenVerifier"]]
    ASE[["AuthSessionEvents"]]
  end
  subgraph notifications["notifications (F19)"]
    NC[NotificationsController] --> IS[InboxService + sync]
    NS[NotificationService] -.implements.-> NP[["NotificationPort"]]
  end
  CAP --> FAP
  CU --> FAP
  MRA --> LMF
  MRA --> FAP
  MRA --> CAP
  ADP --> VAT
  GW --> VAT
  GW --> ASE
  CW -->|RealtimeEvictionPort| HUB
  CU -->|after the insert, best effort| HUB
  CU -->|after the insert, best effort| NP
```

| Caller | Callee | Why |
|---|---|---|
| chat use cases | `FamilyAccessPolicy.getFamilyForActiveMember` | Membership check inside the use case, on every request |
| `SendMessageUseCase` | `HintPublisher.publishToConversation` | `message.created` for a newly stored message only |
| `SendMessageUseCase` | `NotificationPort.notify`, then `HintPublisher.publishToProfiles` | `GROUP_MESSAGES`, `DM_RECEIVED` or `HELP_REQUESTED`, then `notification.created` to each recipient |
| `MarkConversationReadUseCase` | `NotificationPort.conversationRead` | `POST /v1/conversations/:id/read` marks the caller's rows about that conversation read (#321) |
| `SendMessageUseCase` (`PHOTO`) | `MediaAccess.isOwnedBy` | The media must be the sender's own upload to the conversation's family, else `404` |
| `GET /v1/media/:id` (moments module) | `AttachmentAccessRegistry`, with chat's `ChatAttachmentAccess` registered | A chat photo is readable only by readers of a conversation it was sent in; media never imports chat (ADR 0011) |
| `JwtWsAdapter`, `HintsGateway` | `AccessTokenVerifier` (auth) | The same token and Auth Session check as HTTP, before the upgrade and once more after the socket registers |
| `HintsGateway` | `AuthSessionEvents.onSessionEnded` (auth) | Sign-out closes that session's sockets with `4001` at once (#322) |
| `RealtimeHub` | `RealtimeAccess` → `ModuleRealtimeAccess` | Family list and the family and conversation checks, through the same policies REST uses |
| family cleanup worker | `RealtimeEvictionPort.evictFromFamily` | After leave, removal or dissolve, takes the member's sockets out of that family's rooms even when no hint is published |
| family revocation | chat `markLeftForFamily` (in the revocation transaction) | Sets `left_at` on the member's DMs, which archives them |
| comments, check-in, invite claim | `NotificationPort`, `HintPublisher` | `COMMENT_ADDED`, `CHECKIN_CREATED`, `MEMBER_JOINED`, each followed by `notification.created` (#352, #353) |

`RealtimeModule` (`src/modules/realtime/realtime.module.ts`) imports `AuthModule` directly and `FamilyModule` and `ChatModule` through `forwardRef`, which breaks the module cycle. It exports `HintPublisher` and `RealtimeEvictionPort`, both bound to `RealtimeHub`.

Key files:

- Chat: `src/modules/chat/application/{chat.use-cases.ts, direct-conversation.use-cases.ts, sync-messages.use-case.ts, chat.repository.ts, media-access.port.ts, chat-attachment-access.ts}`; `src/modules/chat/domain/{direct-pair-key.ts, message-cursor.ts, message-content.ts}`; `src/modules/chat/infrastructure/prisma-chat.repository.ts`; `src/modules/chat/presentation/{chat.controller.ts, message-changes.controller.ts}`.
- Real time: `src/modules/realtime/application/{hint.ts, hint-publisher.ts, realtime-hub.ts, realtime-access.ts, realtime-eviction.port.ts}`; `src/modules/realtime/presentation/{hints.gateway.ts, jwt-ws.adapter.ts}`; contract [`docs/contracts/realtime-hints.md`](../contracts/realtime-hints.md).
- Notifications: `src/modules/notifications/application/{notification.port.ts, notification.service.ts, inbox.service.ts, sync-notifications.use-case.ts}`; contract [`docs/contracts/notification-port.md`](../contracts/notification-port.md).
- Sync: `src/shared/{sync-cursor.ts, sync.dto.ts}`; contract [`docs/contracts/sync.md`](../contracts/sync.md).
- Android: `app/app/src/main/java/com/familyconnect/app/core/realtime/` (client, backoff, refetch), `core/outbox/MessageOutbox.kt`, `core/help/`, `core/arrived/`, `ui/chat/`, `ui/inbox/`.

### REST and WebSocket surface

| Route | Purpose |
|---|---|
| `GET /v1/families/:id/conversations/group` | Get or create the family group |
| `POST /v1/families/:id/conversations/direct` `{ userId }` | Get or create the open DM with another member |
| `POST /v1/conversations/:id/messages` `{ clientMessageId, type?, body?, location?, mediaId? }` | Send `TEXT` (the default), `LOCATION`, `PHOTO` or `HELP` (group only); idempotent |
| `GET /v1/conversations/:id/messages?cursor&limit` | History, newest first, opaque cursor |
| `POST /v1/conversations/:id/read` | Mark the caller's inbox rows about this conversation read (`204`) |
| `GET /v1/conversations/:id/messages/changes?since&limit` | Sync of one conversation |
| `GET /v1/families/:id/members/changes`, `GET /v1/families/:id/moments/changes` | Sync of members and moments |
| `GET /v1/notifications?cursor&limit`, `GET /v1/notifications/changes`, `GET /v1/notifications/unread-count` | Inbox, its sync, the badge |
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
  media_objects ||--o{ messages : "PHOTO"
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
    timestamptz left_at "set on leave or removal: archives the DM"
  }
  messages {
    uuid id PK
    uuid sender_id FK
    uuid client_message_id "UNIQUE with sender_id"
    enum type "TEXT | PHOTO | LOCATION | HELP"
    text body
    jsonb location_snapshot "LOCATION, optional on HELP"
    uuid media_id FK "PHOTO only"
    timestamptz created_at "history order"
    timestamptz updated_at "database clock"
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

Migrations: `20261201_chat_init`, `20261201_notification_init`, `20261211_family_members_updated_at`, `20261212_chat_messages_updated_at`, `20261212_chat_type_help`, `20261212_notifications_help_requested`, `20261212_sync_moments_notifications` (which also adds `family_members.active_since`) and, from Ngọc Anh, `20261216_chat_photo_media`.

Each invariant is enforced by the database, not only by code, so it holds under concurrency:

| Invariant | Constraint | Test (`test/chat-schema.integration-spec.ts` unless stated) |
|---|---|---|
| One group conversation per family | `UNIQUE(group_family_id)` plus a hand-written `CHECK` tying `group_family_id` and `direct_pair_key` to the type | "keeps one group conversation per family", "rejects a group row whose group key is not its own family" |
| One DM per pair per family | `UNIQUE(family_id, direct_pair_key)`, where `direct_pair_key` sorts the two ids (`domain/direct-pair-key.ts`), so (a, b) and (b, a) give the same key; an archived pair gets a fresh suffixed key | "keeps one direct conversation per pair within a family" |
| A retried send stores one message | `UNIQUE(sender_id, client_message_id)` | "stores one message per sender and clientMessageId" |
| A text message has a body | `CHECK (type <> 'TEXT' OR body IS NOT NULL)` | "rejects a text message without a body" |
| One inbox row per (recipient, event, entity) | `UNIQUE(recipient_id, dedup_key)`, `dedup_key = "<event_type>:<entity_id>"` | `notifications.integration-spec.ts` "dedups concurrent replays of one event to one row" |
| One *unread* group row per recipient per conversation | Same index; reading a `GROUP_MESSAGES` row sets its `dedup_key` to `NULL`, so the next message starts a new row | `notifications.integration-spec.ts` "starts a new group row once the chat is opened" |
| Sync timestamps come from one clock | `BEFORE INSERT` / `BEFORE UPDATE` triggers stamp `updated_at` with `clock_timestamp()` | `sync-messages.e2e-spec.ts` "pages through every change exactly once, also rows stamped in the same millisecond" |

Group access follows active family membership alone: the group's `conversation_members` rows (added when a member opens the group, given `left_at` on leave, cleared on rejoin) are never checked for access. For a DM they are. `family_members.active_since` records when the current membership started, so sync never sends a rejoined member the deletions from before they joined.

## 4. Key flows

### 4.1 Send a message idempotently (F16, F18, F20, T09, T13)

The client generates `clientMessageId` (UUID) once per message and reuses it on every retry. The sender is always the JWT caller; the DTO has no sender field and unknown fields are stripped.

```mermaid
sequenceDiagram
  autonumber
  participant A as Android (sender)
  participant U as SendMessageUseCase
  participant P as ConversationAccessPolicy
  participant R as PrismaChatRepository
  participant H as RealtimeHub
  participant N as NotificationPort
  A->>U: POST /v1/conversations/{id}/messages {clientMessageId, type, ...}
  U->>P: requireMember(caller, id)
  alt missing, other family, inactive member, DM non-participant
    P-->>A: 404 NOT_FOUND (one body for all)
  end
  U->>U: archived DM: 404. PHOTO not the sender's own family upload: 404. HELP outside the group: 400
  U->>R: insertMessageOnce: INSERT ... ON CONFLICT (sender_id, client_message_id) DO NOTHING, then read
  alt stored row differs (conversation, type, body, snapshot or media id)
    U-->>A: 409 CLIENT_MESSAGE_ID_REUSED
  end
  opt created by this call only
    U->>H: message.created (best effort)
    U->>N: notify GROUP_MESSAGES / DM_RECEIVED / HELP_REQUESTED (best effort)
    U->>H: notification.created to each returned recipient
  end
  U-->>A: 201 MessageResponse (the same server id on every retry)
```

The insert is one autocommit statement, so there is no transaction for the inbox row to join and no outbox (#316). Announcing is therefore best effort: each step is wrapped, a failure is logged, and the send still succeeds. Chat history stays the source of truth and the app refetches on resume and reconnect. `insertMessageOnce` returns `created`, true only for the call whose insert stored the row, so a retry, even a racing one, announces nothing.

A `LOCATION` snapshot (and the optional one on `HELP`) is validated (finite numbers, lat ±90, lon ±180, accuracy ≥ 0, `capturedAt` at most 5 minutes in the future) and the repository has no update method, so a snapshot never changes; a retry with other coordinates gets `409` (T09). Tests: `chat.e2e-spec.ts` "stores one message for the same clientMessageId sent twice (T13)", "stores one row when duplicates race (T13)", "answers 409 when a clientMessageId is reused with another body"; `chat-location.e2e-spec.ts` "never changes a stored snapshot when the same message is resent"; `chat-photo.e2e-spec.ts` "returns the stored message on a retry and refuses a different media id"; `chat-help.e2e-spec.ts` "stores one message and one inbox notification of its own for a duplicate send, also when the duplicates race"; `chat-announcements.e2e-spec.ts` "adds no notification and no hint when a send is replayed".

### 4.2 Get-or-create under concurrency (group and DM)

The group uses `UNIQUE(group_family_id)` with insert-then-read (`findOrCreateGroup`). The DM is serialised with family lifecycle changes: inside one transaction the repository locks the family row, then both profiles in id order, re-checks that both are `ACTIVE` members, and returns the open DM of the pair or creates one.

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
  U->>U: reject self (400); caller not an active member: 404
  U->>DB: BEGIN; SELECT family FOR UPDATE; SELECT both profiles FOR UPDATE (id order)
  U->>DB: both still ACTIVE? else 404 (same as an outsider)
  U->>DB: open DM of the pair (both left_at NULL)? return it
  U->>DB: else INSERT conversation + both members (fresh key if an archived one exists)
  U-->>X: 200 {id: C}
  U-->>Y: 200 {id: C} (waited on the lock, then found C)
```

A leave or removal sets `left_at` and archives the DM: the member who stayed keeps its history and can mark it read, but a send gets `404`. After a rejoin, opening the DM creates a **new, empty** conversation; the archived one stays closed (#274, following #289). Tests: `chat.e2e-spec.ts` "creates one group conversation per family, even on concurrent first access"; `chat-direct.e2e-spec.ts` "gives both users one conversation when they open it at the same time", "opens a new DM after a rejoin and keeps the archived one closed"; `chat-direct.integration-spec.ts` "opens one DM per pair when both members open it at once"; `chat-direct-removal.integration-spec.ts` "keeps the removed peer out instead of opening a DM with them".

### 4.3 WebSocket handshake, rooms and hint → REST refetch

```mermaid
sequenceDiagram
  autonumber
  participant A as Android
  participant AD as JwtWsAdapter (verifyClient)
  participant G as HintsGateway
  participant H as RealtimeHub
  participant RA as RealtimeAccess
  participant M as Another module
  A->>AD: HTTP upgrade /v1/realtime, Authorization: Bearer JWT
  alt no, forged or expired token, or ended Auth Session
    AD-->>A: HTTP 401, no socket opens
  end
  AD->>G: handleConnection(identity: userId, sessionId, expiresAt)
  G->>G: remember socket + session; timer: close 4001 at expiresAt
  G->>G: verify the token once more (a sign-out may have landed in between)
  G->>H: connect: family rooms (active memberships) + profile room
  G-->>A: {"event":"ready"} (unless the token expired meanwhile)
  A->>A: refetch over REST after ready
  M->>H: publishToFamily / publishToConversation / publishToProfiles
  H->>RA: per recipient profile: may it still read this family / conversation?
  alt no
    H->>H: leave that family's rooms (or the conversation room); send nothing
  else yes
    H-->>A: {"event":"hint","data":{"type":"message.created",...ids}}
  end
  A->>A: GET .../messages/changes?since=… (REST is the source of truth)
```

Rooms only narrow who **might** receive a hint. Before every delivery the hub asks `RealtimeAccess` again, once per profile, through the same `FamilyAccessPolicy` and `ConversationAccessPolicy` REST uses. So a membership that ends stops delivery at the next hint, with no leave flow having to tell the hub, and a check that throws fails closed (no hint, rooms kept). Conversation rooms are joined lazily: the first conversation hint a profile passes the check for adds it, so a DM created while the socket is open needs no reconnect. The profile room carries `notification.created`, which a profile may always hear about its own inbox. `toWireHint` (`realtime/application/hint.ts`) copies only the id fields listed for each type and rejects any value that is not a UUID.

Close codes: `4001` token expired or session signed out (refresh, then reconnect), `1011` rooms could not load, `1008` no identity (adapter missing), `1001` server restart.

On Android, `RealtimeClient` sends the token in the header, treats an upgrade `401` or a close `4001` as "refresh once, then reconnect", and reconnects on any other close with backoff (1 s doubling to 60 s, up to 25 % jitter, reset after 60 s open). `RealtimeRefetch` turns hints into "refetch now" signals, one per burst, and never shows a hint's ids as data; the chat, Inbox, badge and map refetch through their repositories (#314).

### 4.4 Revocation and sign-out

```mermaid
sequenceDiagram
  autonumber
  participant O as Owner
  participant F as Family revocation
  participant W as Family cleanup worker
  participant H as RealtimeHub
  participant L as LogoutUseCase
  participant G as HintsGateway
  participant B as B's open sockets
  O->>F: DELETE /v1/families/{f}/members/{B}
  F->>F: one transaction: membership INACTIVE, shares stopped, DMs archived (left_at), cleanup task queued
  Note over B: next hint for f: the per-delivery check fails,<br/>B leaves f's rooms, gets nothing. REST for f: 404
  W->>H: evictFromFamily(B, f) (re-checks first: a rejoined B keeps its rooms)
  B->>L: POST /v1/auth/logout (this device or another)
  L->>L: end the Auth Session, announce sessionEnded(sessionId)
  L-->>G: AuthSessionEvents
  G-->>B: close 4001 "Session ended" (B's other sessions stay open)
```

Tests (`realtime.e2e-spec.ts`): "stops family and conversation hints once the membership is inactive", "stops hints on an open socket once the Owner removes the member, before any eviction task runs", "evicts the removed member's open socket from family rooms when the cleanup worker runs", "keeps family and conversation hints after rejoin when an old eviction task runs", "closes an open socket with 4001 when its access token expires", "closes a signed-out session's open sockets with 4001 at once, and no others", "refuses the upgrade once the Auth Session is signed out".

### 4.5 Notification write and group collapse (F19)

```mermaid
sequenceDiagram
  autonumber
  participant Ch as chat
  participant N as NotificationService
  participant DB as PostgreSQL
  participant H as RealtimeHub
  participant B as Recipient B
  Ch->>N: notify({type: GROUP_MESSAGES, familyId, actorId: A, entityId: conversation})
  N->>DB: INSERT ... SELECT active family members except the actor<br/>ON CONFLICT (recipient_id, dedup_key) DO UPDATE count = count + 1 ... RETURNING
  Ch->>H: notification.created to each returned recipient
  Note over DB: 5 messages: one unread row per recipient, count = 5
  B->>Ch: open the chat: POST /v1/conversations/{id}/read
  Ch->>N: conversationRead(B, conversation)
  N->>DB: read_at = now, dedup_key = NULL (GROUP_MESSAGES)
  Ch->>N: next message: notify(...)
  N->>DB: no conflict: a new row with count = 1
```

The other event types (`MEMBER_JOINED`, `COMMENT_ADDED`, `CHECKIN_CREATED`, `DM_RECEIVED`, `HELP_REQUESTED`) use `ON CONFLICT DO NOTHING`, so a replayed event leaves one row and, through `RETURNING`, sends no hint. `HELP_REQUESTED` is one row per help message and never joins the collapsed group row, so it stands out in the inbox. One SQL statement writes all recipients and the recipient list is filtered by the `family_members` join, so a caller cannot notify the actor or an outsider even by mistake. `entityDeleted(id)` handles rows whose entity or parent was deleted: an active recipient's row is soft-deleted, so sync sends a tombstone, and a recipient who already left the family loses the row for good, so they never hear about later deletions there. The inbox never points at a missing object. The inbox query also hides rows of a family the caller has left. Tests: `notifications.e2e-spec.ts` "collapses five group messages into one row with a count and the latest time", "opening the chat marks the row read and the next message starts a new row", "hides the rows of a family the caller has left"; `chat-announcements.e2e-spec.ts` "collapses group messages into one inbox row for each other member, never the sender or another family", "gives a member who left the family no notification and no hint".

### 4.6 Cursor sync (F21)

The client keeps one cursor per stream (`members:<familyId>`, `messages:<conversationId>`, `moments:<familyId>`, `notifications:<recipientId>`) and calls `.../changes?since=<cursor>` while `hasMore`. The cursor is base64url JSON `{v, stream, updatedAt, id}`. It is **unsigned on purpose**, like the history cursor: it is a position, not a credential. Every route checks membership **before** it reads the cursor and the query stays scoped to the stream, so a cursor from another stream gets `400 SYNC_CURSOR_INVALID` and an outsider or removed member gets `404` whatever cursor it sends.

Order is `(updated_at, id)`, so equal timestamps are split by id. A cursor never goes past 5 s behind the **database** clock, so a row stamped just before a read but committed just after it is sent next time (at least once). Tombstones are clamped to `family_members.active_since`: a member never sees deletions from before they joined, also with a rewound cursor. Tests: `sync-messages.e2e-spec.ts` "rejects a cursor from another conversation's stream", "returns 404 to a member removed while offline, even with a valid cursor", "hides messages deleted before the caller joined, also from a rewound cursor"; `sync-notifications.e2e-spec.ts` "never sends another user's rows, and rejects another user's cursor".

## 5. Security model

| Rule | Where it is enforced | Test |
|---|---|---|
| **Outsider gets `404`, same body as "does not exist".** | `ConversationAccessPolicy.requireMember` throws one `NotFoundError` for a missing conversation, a foreign family, an inactive member and a DM non-participant. DM open checks caller and peer under lock with the same error. Sync routes check before reading the cursor. | `chat.e2e-spec.ts` "hides every chat route from a user of another family", "answers an unknown conversation exactly like a hidden one"; `chat-direct.e2e-spec.ts` "hides DMs from a user of another family"; `notifications.e2e-spec.ts` "hides a notification from every other user with the outsider 404" |
| **Membership is checked in the use case, not in a guard.** | Use cases call `FamilyAccessPolicy`. `JwtAuthGuard` only authenticates. The check runs on every request, so revocation applies at once. | `chat.e2e-spec.ts` "hides the chat from a member once their membership is inactive"; `chat-direct.e2e-spec.ts` "closes a DM to a member whose Family Membership becomes inactive", "closes a DM to a member who left it" |
| **A DM is private to its pair.** | The conversation-member check in `requireMember`; chat photos through ADR 0011. | `chat-direct.e2e-spec.ts` "lets the pair chat and keeps a third family member out"; `realtime.e2e-spec.ts` "sends a DM hint to its two members, not to a third member of the family"; `chat-photo.e2e-spec.ts` "lets only conversation readers download a chat photo" |
| **Every route is in the security table.** | `route-security.e2e-spec.ts` records every mounted route and compares it with its `ROUTES` table; a missing or stale entry fails CI. | Registry test; outsider, guessed-id and member-control cases per sensitive route |
| **No forged sender.** | `SendMessageDto` has no sender; `senderId` comes from the JWT. | `chat.e2e-spec.ts` "ignores a forged sender and uses the caller from the token" |
| **Hints carry ids only.** | `toWireHint` copies listed fields only, each must be a UUID. | `hint.spec.ts`; `realtime.e2e-spec.ts` "sends a family hint with ids only to the family, not to another family" |
| **A hint is re-authorised on delivery.** | `RealtimeHub.deliver` asks `RealtimeAccess` per profile before each hint. | `realtime.e2e-spec.ts` "stops hints on an open socket once the Owner removes the member, before any eviction task runs" |
| **Token in header, checked before the upgrade.** | `JwtWsAdapter` in `ws`'s `verifyClient`; a refused upgrade is plain `401`; never a token in the query string. | `realtime.e2e-spec.ts` "refuses the upgrade without a token", "refuses the upgrade with a forged JWT", "refuses the upgrade with an expired JWT" |
| **A socket never outlives its token or session.** | Gateway timer closes with `4001` at `expiresAt`; `AuthSessionEvents` closes a signed-out session's sockets at once; a second token check after registering closes the handshake gap. | `realtime.e2e-spec.ts` "closes an open socket with 4001 when its access token expires", "closes a signed-out session's open sockets with 4001 at once, and no others" |
| **The client cannot talk on the socket.** | The gateway has no message handlers. | `realtime.e2e-spec.ts` "ignores anything the client sends" |

`AGENTS.md` lists this code as security-critical (membership checks, idempotency, WebSocket rooms, token handling). #316, #318, #320, #322, #327 and #328 were read line by line by an AI security reviewer before merge; the human second read is still owed.

## 6. Testing strategy

Three levels on the API, following 6.6 of the architecture, plus JVM tests on Android:

1. **Unit tests** (`bun run test`): use cases with in-memory fakes and a fixed `Clock`, no database. Examples: `chat.use-cases.spec.ts`, `realtime-hub.spec.ts`, `hints.gateway.spec.ts`, `notification.service.spec.ts`, `sync-cursor.spec.ts`.
2. **Integration tests** (`bun run test:integration`): the Prisma repository or the raw schema against real PostgreSQL. `chat-schema.integration-spec.ts` proves each constraint of Section 3 by inserting a violating row; `notifications.integration-spec.ts` proves concurrent dedup and collapse.
3. **End-to-end tests** (`bun run test:e2e`): the real `AppModule` on a random port, real HTTP and real WebSockets, real PostgreSQL (a `postgres:16` service in `.github/workflows/api.yml`).
4. **Android** (`./gradlew testDebugUnitTest`): ViewModels with fake repositories and Turbine, `RealtimeClient` against OkHttp `MockWebServer`, and the golden contract decoding.

### 6.1 Shared harness (#234)

`test/support/` gives every module the same tools: `startTestApp()` boots the app exactly like `main.ts` with a random `JWT_SECRET` and optional overrides; `resetDatabase()` truncates every table except `_prisma_migrations` before each test, so a new table needs no harness change; fixtures `createUser`, `createFamily`, `loginAs`; and `expectOutsider404`, which checks status **and** body. `harness.e2e-spec.ts` tests the harness itself, including that `expectOutsider404` fails when a response leaks the resource. Suites share one database, so they run one at a time.

### 6.2 Route-coverage security suite (#272)

`route-security.e2e-spec.ts` records every route Fastify mounts and compares it with a `ROUTES` table. A route missing from the table, or a stale entry, fails CI. Each sensitive route is called by an active member (a control, so a wrong path cannot make the outsider test pass by accident), by a user of another family and with a guessed id; the last two must get the identical outsider `404`. Exempt routes need a written reason (for example the caller's own inbox). `docs/testing/security-checklist.md` (#284) maps each line of test plan Section 12.2 to the tests that prove it, and `security-checklist-doc.e2e-spec.ts` fails CI when a line has no row or a named test file is missing.

### 6.3 "A security test must be able to fail"

For each rule, the author removed the check once, saw the named test go red, then restored it (from the PR bodies):

| PR | Rule broken on purpose | Result |
|---|---|---|
| #236 | Removed the `FamilyAccessPolicy` call in `ConversationAccessPolicy` | Outsider and inactive-member e2e tests red |
| #238 | `skipDuplicates: false` in `insertMessageOnce` | The three idempotency tests red |
| #274 | Removed the conversation-member check in `ConversationAccessPolicy` | 3 DM e2e tests and the WebSocket DM test red |
| #279 | Removed the owner check in `StartShareUseCase` | Outsider test red; the race test was red (`500`) before the repository fix |
| #316, #321 | Each announcement and read rule (see the PR tables) | The named `chat-announcements.e2e-spec.ts` test red |
| #317 | Removed the access check in `SyncMessagesUseCase`; removed the DM member check | 4 and 2 sync tests red |
| #322 | Logout does not announce; gateway ignores the announcement; no session check after registering | 2 unit + e2e, 5, and 1 tests red |
| #328 | Sent help as `GROUP_MESSAGES`; removed the inbox active-member filter | 1 unit and 2 e2e tests red |
| #330 | Removed `requireUnique` in `saved-places.service.ts` | Race test got `[201, 201, 201, 201]` |

A reviewer still has to repeat this once per PR (`AGENTS.md`, Security).

### 6.4 Idempotency

[`docs/contracts/idempotency.md`](../contracts/idempotency.md) lists every write route with its key, what a replay returns, what a changed body returns and the test that sends the key twice (#279, #330). Chat follows the main rule: a client-chosen key under a unique constraint, scoped to its owner, `ON CONFLICT DO NOTHING` then read. The same rule holds for location shares (`409 COMMAND_ID_CONFLICT` on a changed replay, #283), for comments (#356) and for the Arrived message, whose check-in `requestId` and chat `clientMessageId` both derive from one local command id (#315).

### 6.5 Contract compatibility

- **oasdiff** (#278). The `api.yml` workflow exports the OpenAPI document of the PR and of its base and runs `oasdiff breaking`. A deliberate break needs the `breaking-change-approved` label. `api/oasdiff-severity-levels.txt` lowers one check, a new response enum value, to a warning, because [`06-api-versioning.md`](../srs/06-api-versioning.md) lists it as non-breaking and the app decodes unknown message types as a placeholder (#320).
- **Golden contracts** (#281). `contracts/golden/*.json` are written by the API e2e spec and decoded on Android by the production DTOs (`GoldenContractTest`). A file without a producer, or a DTO field missing from the JSON, fails either side.
- **WebSocket.** The hint contract cannot be expressed in OpenAPI, so it lives in `realtime-hints.md`; clients ignore unknown events, types and fields.

## 7. Design decisions and trade-offs

| Decision | Alternative rejected | Why |
|---|---|---|
| WebSocket **hints + REST refetch** | Push full messages | One read path with one authorization check; a lost, duplicate or late hint is harmless; nothing sensitive on the socket (ADR 0003) |
| Re-check access on **every delivery** | Trust rooms fixed at connect, evict on revocation | Revocation stops hints without the leave flow having to call realtime first; the eviction task only cleans up rooms |
| `@nestjs/websockets` + `ws`, JWT checked in `verifyClient` | Check in `handleConnection` | Refusing before the upgrade means no socket opens for a bad token (#77) |
| Inbox row and hints **after** the insert, best effort | Same transaction, or an outbox | The insert is one autocommit statement; a lost notification must not fail a send, and history is the source of truth (#316) |
| Idempotency by natural key + unique index + `ON CONFLICT DO NOTHING` | `Idempotency-Key` table; catching the unique error | No extra state; correct under races; independent of Prisma's error shape (Section 9.4) |
| `409` when a `clientMessageId` is reused with other content | Silently return the old message | A reused key with different content is a client bug and must be visible |
| An archived DM stays closed; a rejoin gets a new DM | Reopen the old DM | A member who left must not regain history written while they were gone (#289) |
| Group access follows family membership; group member rows are never checked | Check group member rows like a DM's | Revocation needs one write, not two that can drift |
| `HELP` is a message type in the group, with its own inbox row | A separate help entity | One send path, one idempotency rule, one offline queue; the inbox row keeps it from disappearing into "5 new messages" (F20) |
| Unsigned sync cursor | HMAC-signed cursor | The cursor is a position, not a credential: access is checked first and the query is scoped to the stream (#285) |
| **Database clock** for `updated_at` | Prisma `@default(now())` (API clock) | Cursors are compared on the database clock; mixing clocks lost rows (Section 9.1) |
| Notifications soft delete for active recipients | Tombstone table | One `(updated_at, id)` order without a `UNION` |
| In-memory `RealtimeHub` | Redis pub/sub | The MVP runs one API instance |

## 8. Known limits and future work

1. **Single-instance WebSocket.** Rooms live in one process. Scaling out needs sticky sessions plus a shared bus (Redis pub/sub or Postgres `LISTEN/NOTIFY`) behind the same `HintPublisher` port; sign-out and eviction must then reach every instance.
2. **No delivery guarantee.** Hints are lost while the app is offline or killed; there is no FCM push. The client refetches on start, on resume and after every `ready`. Notifications are best effort too: a database failure after the message insert loses the inbox row, not the message.
3. **Family rooms are fixed at connect.** A family joined later is heard after the next reconnect; the app reconnects right after it creates or joins a family, and on every resume.
4. **Hint types not emitted yet.** `location.updated` and `moment.created` are in the contract and the hub, but no module publishes them on `main`. The open map refreshes every 15 s and on `ready` instead; the feed reloads only when it is opened or pulled down.
5. **Rate limiting.** Login, register and invites are rate-limited (`src/shared/rate-limit-policies.ts`); chat send is not.
6. **Notification purge.** Soft-deleted notifications stay in the table; a purge job can come later.
7. **Second reader.** The human line-by-line read of the security-critical PRs in Section 5 is still owed.

## 9. Lessons: bugs found and fixed

Each was found by a test, not by a user, and the fix went into the product code, never into a retry or a skip.

### 9.1 Sync lost rows when the API clock was behind the database clock

- **Symptom.** A sync test that pages through rows stamped in the same millisecond failed now and then on a laptop, never on CI.
- **Cause.** Cursors are measured on the database clock, but Prisma's `@default(now())` stamped rows with the API server's clock. With the API host behind the database (the colima VM was tens of milliseconds ahead), a new row was stamped *before* a cursor already handed out, so that client never received it.
- **Fix.** `BEFORE INSERT` triggers stamp `updated_at` with `clock_timestamp()` whatever the API sends, in `20261211_family_members_updated_at`, `20261212_chat_messages_updated_at` and `20261212_sync_moments_notifications`.
- **Lesson.** One ordering key needs one clock.

### 9.2 Android treated a `4001` close as a network drop

- **Symptom.** In the first client (#136, replaced before merge), `RealtimeClientTest` cases were flaky.
- **Cause.** OkHttp calls `onClosing` on the reader thread; once it answers with `close()`, the writer thread can call `onClosed` while `onClosing` still runs. `onClosed` finished the socket as a plain drop, so the client could reconnect with the expired token instead of refreshing.
- **Fix.** The client on `main` (#302, `OkHttpRealtimeConnector`) reports the close code from `onClosing`, before anything else can finish the socket, and does not handle `onClosed` at all.
- **Lesson.** A flaky concurrency test is a race in the code until proven otherwise.

### 9.3 An oversized upload got a TCP reset instead of `400`

- **Symptom.** An e2e test sending a 1 MiB body failed in 20 of 50 runs with `write EPIPE`.
- **Cause.** Fastify rejects a body over `bodyLimit` from `Content-Length` and closes the connection while the client is still uploading; the unread bytes make the kernel send a reset that can arrive before the response.
- **Fix** (#249): an `onSend` hook drains the unread body (capped at 8 MiB or 5 s) before replying. 0 failed runs in 50 afterwards.

### 9.4 Concurrent `POST /v1/shares` with one `commandId` returned `500`

- **Symptom.** The idempotency audit's race test got `[201, 500, 500, 500]`.
- **Cause.** With the `@prisma/adapter-pg` driver adapter, Prisma 7 does not set `meta.target` on a unique violation; the index name is under `meta.driverAdapterError.cause.constraint.index`.
- **Fix** (#279): accept both error shapes. The same shape later hid a family membership race (#313, fixed in #326).
- **Lesson.** Chat never had this bug because it never inspects the database error: `ON CONFLICT DO NOTHING` followed by a read.

### 9.5 A signed-out socket kept receiving hints

- **Symptom.** Found in review of #318: after a logout, an open socket of that session still received hints until its token expired, up to 15 minutes.
- **Cause.** Nothing told the gateway that a session had ended; and a logout that landed between the handshake check and the socket's registration was missed entirely.
- **Fix** (#322): logout announces `sessionEnded` through `AuthSessionEvents`, the gateway closes that session's sockets with `4001`, and the gateway checks the token once more after registering the socket.

## 10. Questions a jury may ask

**Q1. Two requests send the same message at the same time because of a retry. Why is there only one row, and how do you know?**
The client reuses one `clientMessageId` per message. `messages` has `UNIQUE(sender_id, client_message_id)`, and the repository runs `INSERT … ON CONFLICT DO NOTHING` followed by a read by that key. Postgres serialises the two inserts on the unique index: the loser inserts nothing and reads the winner's row, so both get `201` with the same server id, and only the winner announces it. "stores one row when duplicates race (T13)" fires identical requests in parallel and counts one row. Reusing the key with other content returns `409 CLIENT_MESSAGE_ID_REUSED`.

**Q2. Why does the WebSocket send only ids?**
So there is one read path with one authorization check. Every read goes through REST, where the use case checks active membership on every request. With hints, a lost, duplicate or late hint is harmless because the client refetches. `toWireHint` enforces it: only listed fields, each a UUID.

**Q3. A member is removed while their socket is open. What can they still see?**
Nothing new. REST checks membership on every call, so their next request returns `404`. The hub re-checks every recipient before each hint, so the next hint for that family takes their sockets out of its rooms and sends nothing; the cleanup worker also evicts them even if no hint is sent. Their DMs in that family are archived. The test "stops hints on an open socket once the Owner removes the member, before any eviction task runs" proves the first part without the worker.

**Q4. Why `404` and not `403` for an outsider?**
`403` would confirm that the conversation exists, which lets an attacker probe ids. The same `404` body is returned for "does not exist" and "not yours", and the tests compare the body. The route-coverage suite makes sure no route is forgotten.

**Q5. How do you know your security tests test something?**
Each outsider test has a control (an active member must **not** get `404`); the author of each PR removed the check once and saw the test go red (Section 6.3), and the reviewer repeats it; and `expectOutsider404` has its own test that feeds it a leaking response.

**Q6. Your sync cursor is not signed. Can a client edit it to read more?**
No. The cursor is a position, not a permission. Every `.../changes` route checks active membership before it reads the cursor, and the query only reads that stream. An edited cursor can only move the position inside data the caller may already read, and tombstones are clamped to when their membership started. A cursor for another stream gets `400 SYNC_CURSOR_INVALID`.

**Q7. Why is a help message not an emergency feature?**
It is a chat message to the family with an optional location snapshot: stored once, retried offline, shown with its own inbox row. Delivery to phones is not instant or guaranteed (no push when the app is killed), so the app never presents it as a rescue service.

**Q8. What was the hardest bug?**
The sync clock (Section 9.1): rows stamped with the API clock but compared with a cursor on the database clock, so on a host behind the database a new message could fall behind a cursor already sent and never reach that phone. Database triggers now stamp every insert with the database clock.
