# Realtime hints contract

- **Status:** Agreed for W2-B2 (API) and W3-B3 (Android client). Issue #28.
- **Decision record:** [ADR 0003](../adr/0003-websocket-hints-on-fastify-esm.md).
- **Source of truth in code:** `api/src/modules/realtime/application/hint.ts`.

A hint says "something changed, go and look". It carries ids and a time only. **On a hint, the client refetches over REST.** Hints are best-effort: they are lost while the app is offline, killed or reconnecting. The client also refetches when it starts, when it resumes and after every reconnect. A hint never replaces a REST read.

## Connection

| | |
|---|---|
| URL | `wss://<api-host>/v1/realtime` (debug builds: `ws://10.0.2.2:3000/v1/realtime`) |
| Auth | `Authorization: Bearer <access token>` header on the upgrade request. Never in the query string. |
| Direction | Server to client only. The client sends nothing; anything it sends is ignored. |
| Ready | Once the socket is in its rooms, the server sends `{"event":"ready"}`. Refetch after `ready`, not after `open`, so no change falls in the gap. |
| Keep-alive | The server answers WebSocket pings. Use OkHttp `pingInterval` (for example 30 s). |

The client does **not** subscribe to rooms. The server puts the socket in:

- one room per family where the profile has an **active** membership (`family:<familyId>`), joined on connect,
- one room per conversation the profile may read (`conversation:<conversationId>`): the group chat of each of those families and the direct conversations it has not left, joined on the first hint for that conversation (see below),
- its own profile room (`profile:<profileId>`), joined on connect.

Family rooms are fixed when the socket connects: a family joined later is picked up on the next connect, so the app opens a new socket right after it creates or joins a family. A socket joins a conversation room the first time a hint for that conversation passes its membership check, so a conversation created or reopened while the socket is open (the group chat on first access, a direct conversation when it is opened) needs no reconnect. Rooms only narrow who might receive a hint: before every delivery the server checks each recipient's membership again, through the same access policies REST uses. When a membership ends (leave or removal), every check after the change commits fails, so no hint for that family reaches that profile's open sockets. A failed family check takes them out of the family room and every conversation room of that family; a failed conversation check takes them out of that conversation's room. Leave, removal and dissolve also queue a cleanup task that takes those sockets out of the rooms even when no hint is published; it checks the membership first, so a member who has already rejoined keeps their rooms. The socket stays open but receives nothing more for that family; REST calls for that family then return `404`.

## Refusals and close codes

| When | What the client sees | What the client does |
|---|---|---|
| Missing, forged or expired token, or the Auth Session has ended | HTTP `401` on the upgrade; no socket opens | Refresh the token (`POST /v1/auth/refresh`) once, then reconnect. If refresh fails, the user is signed out. |
| The access token expires while connected | Close `4001` `Token expired` | Refresh the token (`POST /v1/auth/refresh`), then reconnect. |
| The Auth Session is signed out while connected | Close `4001` `Session ended`, as soon as the logout is committed | Same as above: the refresh fails, so the user is signed out on this device. |
| The server could not load the socket's rooms | Close `1011` | Reconnect with backoff. |
| The server restarts | Close `1001`, or the connection drops | Reconnect with backoff. |
| Server misconfiguration (no identity on the socket) | Close `1008` | Reconnect with backoff; report it. |

### Token expiry (`4001`)

The server reads the deadline from the `exp` claim of the access token used on the upgrade and closes the socket at that moment, not earlier. From the deadline on, the socket receives no more hints, even if the close handshake is slow. The access token never outlives its Auth Session, so a session that reaches its own end closes the socket the same way.

A token that is already expired on the upgrade gets HTTP `401`, as in the first row; `4001` is only for a socket that was open. The client treats both the same way: refresh once, then reconnect with the new token. A new socket gets a new deadline; a refresh does not extend the deadline of a socket that is already open, so expect one `4001` per access token lifetime (15 minutes) on a long-lived connection. Hints sent between the close and the next `ready` are lost, as on any reconnect, so refetch after `ready`.

### Sign-out (`4001`)

When `POST /v1/auth/logout` ends an Auth Session, the server closes every open socket of that session with `4001` `Session ended` straight after the logout commits, and those sockets receive no more hints from that moment. Sockets of the same profile's other sessions (other devices) stay open. The close code is the same as for token expiry on purpose: the client does the same thing, and only the refresh tells it whether it is still signed in. The reason text is for logs; do not branch on it.

A socket whose handshake is racing the logout is covered too: the server checks the session once more after the upgrade, before `ready`, and closes the socket with `4001` `Session ended` if it has ended. Such a socket never receives `ready` or a hint, and a new upgrade gets `401`.

Backoff: start at 1 s, double up to 60 s, add jitter, reset after a connection has stayed open for 60 s. Refetch after every `ready`.

## Message format

Every frame from the server is a JSON text frame. Apart from the single `{"event":"ready"}` frame, each one is a hint:

```json
{ "event": "hint", "data": { "v": 1, "type": "<hint type>", "...ids": "...", "occurredAt": "<ISO 8601 UTC>" } }
```

- The outer `{"event": ..., "data": ...}` frame is how Nest's `WsAdapter` routes messages; the hint itself is `data`.
- `v` is the hint payload version, currently `1`. It changes only for a breaking change to the payload. A client ignores a hint whose `v` it does not know; it still refetches on the next `ready` or resume.
- All ids are UUID strings. `occurredAt` is the server time of the change.
- Clients must ignore an unknown `event` or `type`, and unknown fields, so new hints can be added without breaking old apps.
- Hints may arrive twice, late or out of order. Refetching makes that harmless.

## Hints

### `message.created`

Sent to the conversation room, including the sender's own sockets, once per new message (a retried send sends nothing).

```json
{ "event": "hint", "data": { "v": 1, "type": "message.created", "familyId": "0b8f3b4e-7a52-4b8e-9a51-2f3c4d5e6f70", "conversationId": "1c9a4c5f-8b63-4c9f-8b62-3a4d5e6f7a81", "messageId": "2dab5d60-9c74-4dab-9c73-4b5e6f7a8b92", "occurredAt": "2026-12-02T08:30:00.000Z" } }
```

Refetch: `GET /v1/conversations/{conversationId}/messages` (chat contract, W1-B4).

### `location.updated`

Sent to the profile rooms of the share's recipients only, not to the whole family, because a location can be shared with only some members.

```json
{ "event": "hint", "data": { "v": 1, "type": "location.updated", "familyId": "0b8f3b4e-7a52-4b8e-9a51-2f3c4d5e6f70", "profileId": "3ebc6e71-ad85-4ebc-8d84-5c6f7a8b9ca3", "occurredAt": "2026-12-02T08:30:00.000Z" } }
```

`profileId` is the person whose location changed. Refetch: `GET /v1/families/{familyId}/locations`.

### `moment.created`

Sent to the family room.

```json
{ "event": "hint", "data": { "v": 1, "type": "moment.created", "familyId": "0b8f3b4e-7a52-4b8e-9a51-2f3c4d5e6f70", "momentId": "4fcd7f82-be96-4fcd-9e95-6d7a8b9cadb4", "occurredAt": "2026-12-02T08:30:00.000Z" } }
```

Refetch: the family's moments feed (F11; endpoint defined by the moments contract).

### `notification.created`

Sent to the recipient's profile room only, after the notification is committed: when a row is created, and again when a group chat row collapses another message into it.

```json
{ "event": "hint", "data": { "v": 1, "type": "notification.created", "notificationId": "50de8093-cfa7-40de-8fa6-7e8b9cadbec5", "occurredAt": "2026-12-02T08:30:00.000Z" } }
```

Refetch: the inbox (F19; endpoint defined by the notifications contract).

## What a hint never carries

No message text, captions, coordinates, names, emails, photos, URLs or tokens. The server enforces this: each hint type lists its fields, only those fields are copied to the wire, and every id must be a UUID.
