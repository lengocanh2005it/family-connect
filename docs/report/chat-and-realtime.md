# Chat and Real-Time Updates

> Draft for W5-B2 (issue #66). Author: Văn Bảo. Condensed from the module note `docs/modules/chat-realtime.md` (W4-B1).
> Refreshed on 23 Dec 2026 against the code on `main` (`c3ec90e`). Everything described here is merged, and every test named here exists on `main`.

## 1. Scope

The communication module gives a family a private place to talk and a way to learn that something changed:

- **Family group chat (F16, P0):** one conversation per family, text messages, history newest first, safe retries.
- **Direct messages (F17, P1):** one open conversation per pair of members in a family, even if both open it at once.
- **Real-time hints:** a WebSocket that tells a connected device "something changed, fetch it". It carries identifiers only.
- **Activity inbox (F19, P1):** notification rows written by other modules, with group messages collapsed into one row per conversation.
- **Location snapshots (F18):** a one-off point with accuracy and capture time, sent as a chat message and never updated. In the group chat, one tap takes one fix and sends it; tapping the card opens a map at that point.
- **Photo messages (F18):** built on private media storage. A `PHOTO` may reference only a photo the sender uploaded to that family, and only someone who may read the conversation can download it (ADR 0011).
- **Help message (F20):** a text with an optional location snapshot, sent to the whole family group with its own inbox row. It asks the family for attention; it is not an emergency service.
- **Cursor sync (F21):** `.../changes` routes that return what changed after a cursor, with tombstones. The API is complete; the Android app does not call these routes yet (Section 4.5).

There is no push notification when the app is killed; see the limits chapter.

## 2. Architecture

The module follows the same four layers as the rest of the API (domain, application, infrastructure, presentation). Other modules are reached only through their application ports, which `eslint-plugin-boundaries` enforces.

```mermaid
flowchart LR
  subgraph chat
    CC[ChatController] --> CU[Chat use cases]
    CU --> CAP[ConversationAccessPolicy]
    CU --> CR[["ChatRepository"]]
    CU --> MA[["MediaAccess"]]
  end
  subgraph family
    FAP[FamilyAccessPolicy]
    CW[Family cleanup worker]
  end
  subgraph realtime
    GW[HintsGateway] --> HUB[RealtimeHub]
    HUB --> RA[["RealtimeAccess"]]
    ADP[JwtWsAdapter]
  end
  subgraph notifications
    NP[["NotificationPort"]]
  end
  subgraph auth
    VAT[["AccessTokenVerifier"]]
    ASE[["AuthSessionEvents"]]
  end
  CAP --> FAP
  RA --> FAP
  RA --> CAP
  CU -->|after the insert, best effort| HUB
  CU -->|after the insert, best effort| NP
  ADP --> VAT
  GW -->|listen for sign-out| ASE
  CW -->|evict removed member| HUB
```

| Route | Purpose |
|---|---|
| `GET /v1/families/:id/conversations/group` | Get or create the family group |
| `POST /v1/families/:id/conversations/direct` | Get or create the open direct message with another member |
| `POST /v1/conversations/:id/messages` | Send text (1–4000 characters), a location snapshot, a photo or a help message (group only); idempotent |
| `GET /v1/conversations/:id/messages?cursor&limit` | History, newest first, opaque cursor |
| `POST /v1/conversations/:id/read` | Mark the caller's inbox rows about this conversation read |
| `GET /v1/conversations/:id/messages/changes?since&limit` | Sync: changes and tombstones after a cursor |
| `GET /v1/notifications`, `…/unread-count`, `…/changes` | Inbox, badge, sync |
| `POST /v1/notifications/:id/read`, `…/read-all` | Mark read |
| `wss://…/v1/realtime` | Server-to-client hints; token in the `Authorization` header |

## 3. Data model and invariants

Every invariant is enforced by a database constraint, so it also holds when two requests race.

| Invariant | Constraint |
|---|---|
| One group conversation per family | `UNIQUE(group_family_id)` plus a `CHECK` on the conversation type |
| One open direct conversation per pair per family | `UNIQUE(family_id, direct_pair_key)`; the key is the two sorted user ids, and an archived pair gets a fresh key |
| A retried send stores one message | `UNIQUE(sender_id, client_message_id)` |
| One unread group row per recipient and conversation | `UNIQUE(recipient_id, dedup_key)`; reading the row sets its key to `NULL` |
| Sync timestamps use one clock | Triggers stamp `updated_at` with the database clock on every insert and update |

Group access follows active family membership alone, so a revocation applies to the group at once. A direct message also checks its two members, and is archived when one of them leaves the family. History uses a keyset cursor on `(created_at, id)` with millisecond precision, which stays stable while new messages arrive.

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
  alt same key, different type, body, snapshot, photo or conversation
    U-->>A: 409 CLIENT_MESSAGE_ID_REUSED
  else
    U-->>A: 201, same server id on every retry
  end
  U->>U: after the insert, new message only, best effort: hint message.created, inbox rows
```

PostgreSQL serialises concurrent inserts on the unique index: the loser inserts nothing and reads the winner's row. The code never inspects the database error, which avoided the Prisma 7 error-shape defect described in the testing chapter. An idempotent replay stores nothing, notifies nobody and publishes no hint. Announcing a new message is best effort: a failure is logged and the send still succeeds, because the chat history is the source of truth. A location snapshot follows the same path: its coordinates are checked (latitude ±90, longitude ±180, accuracy ≥ 0, capture time at most 5 minutes ahead of the server), the repository has no update method, and resending other coordinates under the same key returns `409`, so a snapshot can never turn into live tracking (T09).

### 4.2 Hints, not payloads

The WebSocket carries only identifiers (for example `{"type":"message.created","conversationId":"…"}`); the device then fetches the data over REST. This gives one read path with one authorization check. A hint that is lost, duplicated or reordered is harmless, because the open chat, inbox and map fetch again after every `ready` frame, and the app reconnects each time it comes back to the screen. `toWireHint` enforces the rule in code: it copies only the listed fields and rejects any value that is not a UUID, so text, names or coordinates cannot reach the socket. The approach was validated by a spike on Fastify with native ESM (ADR 0003).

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
  AD->>H: register, check the token once more, join the family rooms and the profile room
  H-->>A: {"event":"ready"}
  Note over A,H: close 4001 at token expiry or when this session signs out
```

The token is checked before the upgrade, so no socket ever opens for a bad token, and it is never placed in the query string, where proxies would log it. The server alone decides the rooms. A socket is closed with code `4001` when its access token expires (at most 15 minutes) or as soon as its Auth Session is signed out (ADR 0004). The gateway checks the token a second time after it registers the socket, so a sign-out during the handshake is not missed (#322).

Rooms only narrow who *might* receive a hint. Before each delivery the hub asks, once per profile, whether that person may still read the family or the conversation, through the same policies REST uses. A removed member therefore gets nothing from the next hint on, even if no other code tells the hub, and a check that fails with an error sends nothing. Conversation rooms are joined at the first hint that passes this check, so a new direct message needs no reconnect. A cleanup worker also takes a removed member's sockets out of the family's rooms when no hint is sent. The revocation itself is one transaction: it ends the membership, stops the member's shares and archives their direct messages (#289).

### 4.4 Activity inbox

Other modules write inbox rows through `NotificationPort`. One SQL statement selects recipients from active family members other than the actor, so a caller cannot notify an outsider by mistake. Group messages use `ON CONFLICT DO UPDATE count = count + 1`, so five messages give one row "5 new messages"; opening the chat releases the key and the next message starts a new row. Other events use `ON CONFLICT DO NOTHING`, so a replayed event leaves one row. A help message has a row of its own and never joins the collapsed group row.

| Event | Written by | Recipients |
|---|---|---|
| `GROUP_MESSAGES`, `DM_RECEIVED`, `HELP_REQUESTED` | Chat (#316, #328) | The family; the other member; the family |
| `COMMENT_ADDED` | Moments (#352) | The author of the moment |
| `CHECKIN_CREATED` | Check-in (#353) | The family, except for a check-in at a private place, which notifies nobody |
| `MEMBER_JOINED` | Invite claim (#353) | The family |

Each new row is followed by a `notification.created` hint to its recipient. Reactions notify nobody. Two hint types, `moment.created` and `location.updated`, are defined in the contract but no module sends them yet.

### 4.5 Catching up after being offline

**In the API.** There is one cursor per stream: a family's members, its moments, a conversation's messages, and the caller's own inbox. A client asks for `.../changes?since=<cursor>` until `hasMore` is false. The cursor names its stream and is **unsigned on purpose**: it is a position, not a permission. Membership is checked before the cursor is read and the query stays inside the stream, so an edited cursor can only move within data the caller may already read; a cursor from another stream gets `400 SYNC_CURSOR_INVALID`. A member never sees deletions from before they joined. Rows are ordered by `(updated_at, id)`, and the last cursor stays 5 seconds behind the database clock, so a row committed just after a read is sent next time. Both times come from the database clock: when rows were stamped by the API server's clock, a server running behind the database could stamp a new message *before* a cursor already sent, and that phone would never have received it (testing chapter, Section 2.9).

**On Android today.** The app does not call the `.../changes` routes yet. It fetches the newest page again and merges it into the Room cache; each page and its position are saved in one transaction (#287). The open map also refreshes every 15 seconds and the inbox badge every 30 seconds, while the feed reloads when it is opened or pulled down. Text, photo and help messages that could not be sent wait in an outbox, and WorkManager sends them again with the same `clientMessageId` (#293, #328, #355), so the idempotency rule of Section 4.1 is what prevents a duplicate. A location snapshot is not queued: after a network failure the user sends it again by hand.

## 5. Security

| Rule | Enforcement | Evidence |
|---|---|---|
| Outsider gets `404`, same body as "does not exist" | `ConversationAccessPolicy` throws one error for every case | Outsider e2e tests; route-coverage suite |
| Membership checked in the use case on every request | Use cases call `FamilyAccessPolicy`; the guard only authenticates | "hides the chat from a member once their membership is inactive" |
| No forged sender | Sender taken from the token | "ignores a forged sender and uses the caller from the token" |
| A chat photo is private to its conversation | Media access asks the conversation policy (ADR 0011) | "lets only conversation readers download a chat photo" |
| Hints carry ids only | `toWireHint` | `hint.spec.ts`; "sends a family hint with ids only to the family, not to another family" |
| A hint is authorized again on delivery | `RealtimeHub` asks the access policies for each profile | "stops hints on an open socket once the Owner removes the member, before any eviction task runs" |
| A socket never outlives its token or session | Expiry timer, sign-out event, second check after registering | "closes an open socket with 4001 when its access token expires", "closes a signed-out session's open sockets with 4001 at once, and no others" |

The authors removed these rules one at a time and saw a test go red (testing chapter, Section 2.5); the reviewer's repeat is still owed. A `404` instead of `403` avoids confirming that an identifier exists.

## 6. Design decisions

| Decision | Rejected alternative | Reason |
|---|---|---|
| Hints plus REST refetch | Full messages over the socket | One authorization path; loss-tolerant; nothing sensitive on the socket |
| Natural key, unique index, `ON CONFLICT DO NOTHING` | Generic `Idempotency-Key` table | No extra state; correct under races |
| `409` on a reused key with another body | Return the old message silently | A client bug must be visible |
| In-memory `RealtimeHub` | Redis pub/sub | One API instance in the MVP; fewer moving parts |
| Keyset cursor | Offset pagination | Stable while messages arrive |
| Check access before every hint | Trust the rooms joined at connect | A removal needs no message to the hub; an error sends nothing |
| Unsigned sync cursor on `(updated_at, id)` | HMAC-signed cursor | It is a position, not a credential: access is checked first |
| Database clock for sync | API server clock | One clock for ordering, so no row falls behind a cursor |
