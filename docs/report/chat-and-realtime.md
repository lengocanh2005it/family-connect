# Chat and Real-Time Updates

> Draft for W5-B2 (issue #66). Author: Văn Bảo. Condensed from the module note `docs/modules/chat-realtime.md` (W4-B1, PR #138).
> Status on 1 Dec 2026: the code is in open pull requests (#78–#150) and ran together, green, on an integration branch of all of Văn Bảo's open pull requests. *(in review: #N)* is a status note, not a doubt. *(not on `main` yet)* marks work that is not merged; its owner and issue are in a `PENDING` marker. `<!-- PENDING: … -->` names what still waits and who it waits for.

## 1. Scope

The communication module gives a family a private place to talk and a way to learn that something changed:

- **Family group chat (F16, P0):** one conversation per family, text messages, history newest first, safe retries.
- **Direct messages (F17, P1):** exactly one conversation per pair of members in a family.
- **Real-time hints:** a WebSocket that tells a connected device "something changed, fetch it". It carries identifiers only.
- **Activity inbox (F19, P1):** notification rows written by other modules, with group messages collapsed into one row per conversation.
- **Location snapshots (F18):** a one-off point with accuracy and capture time, sent as a chat message and never updated *(in review: #150; Android display #162)*. The composer button that takes one fix, shows a preview and sends only on Send is *(not on `main` yet)* <!-- PENDING: location snapshot button in chat (Tuấn Anh, #42) -->.
- **Cursor sync (F21):** `.../changes` routes that return what changed since a signed cursor, with tombstones *(in review: #144–#149)*.

Photo messages are planned on top of private media storage *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32); chat photo messages, API (Văn Bảo, #42); chat photo messages, Android (Văn Bảo, #42) -->: a `PHOTO` may reference only a photo the sender uploaded to that family, and only someone who may read the conversation can download it. On `main` a photo send still returns `400`. There is no push notification when the app is killed; see the limits chapter.

## 2. Architecture

The module follows the same four layers as the rest of the API (domain, application, infrastructure, presentation). Other modules are reached only through their application ports, which `eslint-plugin-boundaries` enforces.

```mermaid
flowchart LR
  subgraph chat
    CC[ChatController] --> CU[Chat use cases]
    CU --> CAP[ConversationAccessPolicy]
    CU --> CR[["ChatRepository"]]
  end
  subgraph family
    FAP[FamilyAccessPolicy]
  end
  subgraph realtime
    GW[HintsGateway] --> HUB[RealtimeHub]
    ADP[JwtWsAdapter]
  end
  subgraph notifications
    NP[["NotificationPort"]]
  end
  subgraph auth
    VAT[["AccessTokenVerifier"]]
    LO[LogoutUseCase]
  end
  CAP --> FAP
  CU -->|after commit| HUB
  CU --> NP
  ADP --> VAT
  LO -->|close sockets| HUB
```

| Route | Purpose |
|---|---|
| `GET /v1/families/:id/conversations/group` | Get or create the family group |
| `POST`, `GET /v1/families/:id/conversations/direct` | Get or create a direct message; list the caller's |
| `POST /v1/conversations/:id/messages` | Send text (1–4000 characters) or a location snapshot, idempotent |
| `GET /v1/conversations/:id/messages?cursor&limit` | History, newest first, opaque cursor |
| `GET /v1/conversations/:id/messages/changes?since&limit` | Sync: changes and tombstones after a signed cursor |
| `GET /v1/notifications`, `…/unread-count`, `…/changes`, `POST …/read` | Inbox, badge, sync, mark read |
| `wss://…/v1/realtime` | Server-to-client hints; token in the `Authorization` header |

## 3. Data model and invariants

Every invariant is enforced by a database constraint, so it also holds when two requests race.

| Invariant | Constraint |
|---|---|
| One group conversation per family | `UNIQUE(group_family_id)` plus a `CHECK` on the conversation type |
| One direct conversation per pair per family | `UNIQUE(family_id, direct_pair_key)`; the key is the two sorted user ids |
| A retried send stores one message | `UNIQUE(sender_id, client_message_id)` |
| One unread group row per recipient and conversation | `UNIQUE(recipient_id, dedup_key)`; reading the row sets its key to `NULL` |
| Sync timestamps use one clock | Triggers stamp `updated_at` (and a message's `created_at`) with the database clock on every insert and update |

Group access follows active family membership, so a group has no per-member rows and a revocation needs a single write. History uses a keyset cursor on `(created_at, id)` with millisecond precision, which stays stable while new messages arrive.

## 4. Key mechanisms

### 4.1 Idempotent send (T13)

The client generates a `clientMessageId` once per message and reuses it on every retry. The sender is always the authenticated caller; the request body has no sender field.

```mermaid
sequenceDiagram
  participant A as Android
  participant U as SendMessageUseCase
  participant DB as PostgreSQL
  A->>U: POST /conversations/{id}/messages {clientMessageId, body}
  U->>U: ConversationAccessPolicy (404 if not a member)
  U->>DB: INSERT … ON CONFLICT (sender_id, client_message_id) DO NOTHING
  U->>DB: SELECT by (sender_id, client_message_id)
  alt same key, different body, snapshot or conversation
    U-->>A: 409 CLIENT_MESSAGE_ID_REUSED
  else
    U-->>A: 201, same server id on every retry
  end
  U->>U: after commit: hint message.created, inbox row (new message only)
```

PostgreSQL serialises concurrent inserts on the unique index: the loser inserts nothing and reads the winner's row. The code never inspects the database error, which avoided the Prisma 7 error-shape defect described in the testing chapter. An idempotent replay stores nothing, notifies nobody and publishes no hint *(in review: #142)*. A location snapshot follows the same path: its coordinates are checked (latitude ±90, longitude ±180, accuracy ≥ 0, capture time at most 5 minutes ahead of the server), the repository has no update method, and resending other coordinates under the same key returns `409`, so a snapshot can never turn into live tracking (T09).

### 4.2 Hints, not payloads

The WebSocket carries only identifiers (for example `{"type":"message.created","conversationId":"…"}`); the device then fetches the data over REST. This gives one read path with one authorization check. A hint that is lost, duplicated or reordered is harmless, because the client refetches on start, on resume and after every `ready` frame. `toWireHint` enforces the rule in code: it copies only the listed fields and rejects any value that is not a UUID, so text, names or coordinates cannot reach the socket. The approach was validated by a spike on Fastify with native ESM (ADR 0003).

### 4.3 Handshake, rooms and eviction

```mermaid
sequenceDiagram
  participant A as Android
  participant AD as JwtWsAdapter
  participant H as RealtimeHub
  A->>AD: upgrade /v1/realtime, Authorization: Bearer
  alt invalid token or ended session
    AD-->>A: HTTP 401, no socket
  end
  AD->>H: register, then join family:F and conversation:C rooms
  H-->>A: {"event":"ready"}
  Note over A,H: close 4001 at token expiry or on logout of this session
```

The token is checked before the upgrade, so no socket ever opens for a bad token, and it is never placed in the query string, where proxies would log it. The server alone decides the rooms at connect time. A socket is closed with code `4001` when its access token expires (at most 15 minutes) or when its Auth Session is logged out (ADR 0004). When a member is removed, `FamilyRoomEviction` takes all their sockets out of that family's rooms and remembers the eviction, so a socket still loading its rooms cannot rejoin. The revocation flow calls it after commit, once the same transaction has stopped the member's shares and set `left_at` on their conversations *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->; its T10 e2e shows a family hint reaching the Owner's socket but not the removed member's.

### 4.4 Activity inbox

Other modules write inbox rows through `NotificationPort`. One SQL statement selects recipients from active family members other than the actor, so a caller cannot notify an outsider by mistake. Group messages use `ON CONFLICT DO UPDATE count = count + 1`, so five messages give one row "5 new messages"; opening the chat releases the key and the next message starts a new row. Other events use `ON CONFLICT DO NOTHING`, so a replayed event leaves one row. Check-in writes `CHECKIN_CREATED` *(not on `main` yet)* <!-- PENDING: check-in API (Tuấn Anh, #45) -->. Invite claim (`MEMBER_JOINED`, family-scoped: the entity is the membership, so joining a second family notifies again but a rejoin does not), new moments (`moment.created` hint to the family room) and comments (`COMMENT_ADDED` to the moment author only) are wired by the notifications integration work *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) -->, each inside its own transaction and only on a real insert; reactions send nothing.

### 4.5 Catching up after being offline

Each client keeps one cursor per stream (a family's members, a conversation's messages, its own inbox) and asks for `.../changes?since=<cursor>` until `hasMore` is false. The cursor is signed with a key derived from the JWT secret and bound to its stream, so an edited cursor gets `400 SYNC_CURSOR_INVALID` and the client resyncs from a snapshot; membership is checked before the cursor is even read. Rows are ordered by `(updated_at, id)`, and the last cursor stays 5 seconds behind the database clock, so a row committed just after a read is sent next time. Both timestamps come from the database clock: when they came from the API server's clock, a server running behind the database could stamp a new message *before* a cursor already sent, and that phone never received it (testing chapter, Section 2.9).

On Android the Room cache *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) --> saves each `messages/changes` page and its cursor in one transaction, so the catch-up survives a restart, and the outbox *(not on `main` yet)* <!-- PENDING: chat outbox (Huy, #39) --> resends an unsent message from WorkManager with the same `clientMessageId`, so the server's idempotency rule (Section 4.1) is what prevents a duplicate.

## 5. Security

| Rule | Enforcement | Evidence |
|---|---|---|
| Outsider gets `404`, same body as "does not exist" | `ConversationAccessPolicy` throws one error for every case | Outsider e2e tests; route-coverage suite |
| Membership checked in the use case on every request | Use cases call `FamilyAccessPolicy`; the guard only authenticates | "hides the chat from a member once their membership is inactive" |
| No forged sender | Sender taken from the token | "ignores a forged sender" |
| Hints carry ids only | `toWireHint` | `hint.spec.ts`, rooms e2e |
| A socket never outlives its token or session | Expiry timer and logout disconnect | `realtime-rooms.e2e-spec.ts` |

Each of these tests was shown to fail when its rule was removed (testing chapter, Section 2.5). A `404` instead of `403` avoids confirming that an identifier exists.

## 6. Design decisions

| Decision | Rejected alternative | Reason |
|---|---|---|
| Hints plus REST refetch | Full messages over the socket | One authorization path; loss-tolerant; nothing sensitive on the socket |
| Natural key, unique index, `ON CONFLICT DO NOTHING` | Generic `Idempotency-Key` table | No extra state; correct under races |
| `409` on a reused key with another body | Return the old message silently | A client bug must be visible |
| In-memory `RealtimeHub` | Redis pub/sub | One API instance in the MVP; fewer moving parts |
| Keyset cursor | Offset pagination | Stable while messages arrive |
| Signed sync cursor on `(updated_at, id)`, database clock | `?since=` on the list routes; API server clock | One response shape per route; one clock for ordering, so no row falls behind a cursor |
