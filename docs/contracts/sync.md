# Cursor sync contract (W3-B6, F21)

After being offline, the app asks each resource for what changed since its
last cursor and gets upserts plus tombstones. Swagger (`/docs`) is the source
of truth for field types; this page explains how to use it.

## Routes

| Resource | Route | `changes` item | Tombstone `id` |
|---|---|---|---|
| Family members | `GET /v1/families/{id}/members/changes` | `FamilyMemberDto` (`userId`, `displayName`, `role`) | `userId` |
| Messages | `GET /v1/conversations/{id}/messages/changes` | `MessageResponseDto` | message `id` |
| Notifications | `GET /v1/notifications/changes` | `NotificationDto` | notification `id` |
| Moments (planned) | `GET /v1/families/{id}/moments/changes` | moment DTO | moment `id` |

Every route takes the same query and returns the same envelope:

```
GET ...?since=<cursor>&limit=100          (both optional; limit 1–500, default 100)

200 {
  "changes":    [ ... ],                   // upsert by id
  "tombstones": [ { "id", "deletedAt" } ], // delete locally
  "nextCursor": "eyJ2IjoxLC....Q2x3",      // always present
  "hasMore":    false
}
```

These routes sit next to the existing list routes instead of adding `?since=`
to them, because the response shape is different (`changes`/`tombstones`
instead of a plain array or a history page) and Kotlin DTOs must not change
with a query parameter.

## Client algorithm

Keep one cursor per stream in `sync_metadata`, keyed by route and ID (for
example `members:<familyId>`, `messages:<conversationId>`).

```
cursor = sync_metadata[stream]          // null on first sync
do {
  page = GET route?since=cursor         // omit since when cursor is null
  in one Room transaction:
    upsert page.changes by id
    delete page.tombstones by id        // unknown ids: ignore
    sync_metadata[stream] = page.nextCursor
  cursor = page.nextCursor
} while (page.hasMore)
```

- Apply pages in order and save the cursor in the same transaction as the
  rows, so a crash never skips or half-applies a page.
- Without `since` the server sends a snapshot: every live item, no
  tombstones. Use it on first open or after a reset.
- The same item can arrive twice (see "Guarantees"); upserts and deletes by
  id make that harmless.
- `404 NOT_FOUND`: the caller is no longer an active member (or the
  conversation is gone, or the caller left the DM). Delete the cached data of
  that family or conversation and its cursor (Section 8, "member kicked while
  offline").
- `400 SYNC_CURSOR_INVALID`: the cursor is corrupt, from another stream,
  from before a server key rotation, or older than 30 days (see "Cursor
  age"). Drop it and sync again without `since` (that is a full refetch).
- `401`: refresh the token and retry the same call.
- If these routes are unavailable, fall back to the full refetch of the list
  route (`GET /families/{id}/members`, message history).

## Cursor

The cursor is opaque. Never parse, build or compare it on the client.

Server side it is `base64url(payload).base64url(hmac)`, where the payload
holds a version, the stream (`members:<familyId>`) and the position
`(updatedAt, id)` of the last item sent. The HMAC key is derived from the
server secret, so an edited cursor or one used on another stream is rejected
with `SYNC_CURSOR_INVALID`. The cursor never grants access: membership is
checked on every call before the cursor is read, so an outsider gets `404`
whatever cursor it sends.

## Cursor age

A cursor is valid for **30 days after the response that issued it**
(`SYNC_CURSOR_MAX_AGE_MS`). After that the server answers `400
SYNC_CURSOR_INVALID` and the client resyncs without `since`, as above. A
device that syncs at least once a month never sees this; one that was off
for longer gets a full refetch instead of a partial one.

This is what lets the retention job purge old tombstones: a tombstone is only
deleted once its last change is older than the max age plus one day, so every
cursor the server still accepts was issued after the client had already
received it. Each response issues a fresh cursor, even when nothing changed,
so a quiet stream does not expire as long as the app keeps syncing.

## Guarantees

- **Order.** Items come oldest change first, ordered by `(updatedAt, id)`.
  Rows changed at the same millisecond are split by id, so paging never skips
  or repeats one of them.
- **Monotonic.** A stream's cursor never moves backwards.
- **At least once.** A cursor never goes past the point 5 seconds behind the
  database clock, so a change committed just after the read is not lost.
  Changes in those 5 seconds are sent again next time. A page that is full
  but reaches into those 5 seconds comes with `hasMore: false`; the rest
  arrives on the next sync.
- **Tombstones.** A member who left or was removed (`INACTIVE`) and a deleted
  message come back as tombstones only, with no name or body. A rename comes
  back as a change of every membership of that profile.
- **Notifications.** A new event collapsed into a row (`count`, `latestAt`)
  and a read (`readAt`) come back as a change of that row. A notification
  whose target was deleted, and every notification of a family the user left,
  come back as tombstones; after a rejoin the latter come back as changes.
  The stream is the caller's own: there is no `404`, and another user's
  cursor gets `400 SYNC_CURSOR_INVALID`.
- **Not realtime.** WebSocket hints still tell an open screen to refetch; sync
  is for catching up after being offline.
- **Reading messages marks the chat read.** Every successful call to
  `messages/changes` counts as opening that conversation for the caller: its
  unread `GROUP_MESSAGES` / `DM_RECEIVED` Inbox rows become read, as with the
  first page of `messages` ([notification port](notification-port.md)). An
  open chat that catches up here leaves no unread row behind.

## How a resource plugs in (server)

`updated_at TIMESTAMPTZ(3)` plus an index on `(scope_id, updated_at, id)`,
kept current by the `sync_touch_updated_at` trigger (migration
`20261201_sync_updated_at`), and a soft delete (`deleted_at`, `INACTIVE`).
The use case checks access first, then calls the shared
`SyncCursors.decode` / `SyncCursors.page` with its stream name; the
controller maps the page with `toSyncPageDto`. Notifications use the stream
`notifications:<recipientId>` (migration `20261201_notification_sync`: soft
delete, plus a trigger that touches a user's notifications of a family when
their membership status changes) and moments `moments:<familyId>`, with the
same cursor format and envelope.
