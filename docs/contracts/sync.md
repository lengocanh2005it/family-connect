# Cursor sync contract (W3-B6, F21)

After being offline, the app asks each resource what changed since its last
cursor and gets upserts plus tombstones. Swagger (`/docs`) is the source of
truth for field types; this page explains how to use the routes.

## Routes

| Resource | Route | Status | `changes` item | Tombstone `id` |
|---|---|---|---|---|
| Family members | `GET /v1/families/{id}/members/changes` | live | `FamilyMemberDto` (`userId`, `displayName`, `role`) | `userId` |
| Messages | `GET /v1/conversations/{id}/messages/changes` | live | `MessageResponseDto` | message `id` |
| Moments | `GET /v1/families/{id}/moments/changes` | live | `MomentResponseDto` (as `GET /families/{id}/moments`) | moment `id` |
| Notifications | `GET /v1/notifications/changes` | live | `NotificationDto` (as `GET /notifications`) | notification `id` |

Every route takes the same query and returns the same envelope:

```
GET ...?since=<cursor>&limit=100          (both optional; limit 1–500, default 100)

200 {
  "changes":    [ ... ],                   // upsert by id
  "tombstones": [ { "id", "deletedAt" } ], // delete locally; no content
  "nextCursor": "eyJ2IjoxLC...",           // always present
  "hasMore":    false
}
```

These are separate `/changes` routes rather than a `?since=` on the list
routes, because the response shape differs (`changes` and `tombstones`
instead of a plain array or a history page), and a Kotlin DTO must not
change with a query parameter.

## Client algorithm

Keep one cursor per stream in `sync_metadata`, keyed by route and ID (for
example `members:<familyId>`, `messages:<conversationId>`,
`moments:<familyId>`, and one `notifications` cursor per signed-in profile).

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
- Without `since` the server sends a snapshot: every live item and no
  tombstones. Use it on first open or after a reset. Only that first page
  replaces the cached list; the following pages (called with `since`) are
  applied like any other page and may carry tombstones.
- The same item can arrive twice (see "Guarantees"), and a tombstone can name
  an item the client never had (removed while the snapshot was read).
  Upserts and deletes by id, ignoring unknown ids, make both harmless.
- `404 NOT_FOUND`: the caller is no longer an active member (or the
  conversation is gone). Delete the cached data of that family or
  conversation and its cursor (Section 8, "member kicked while offline").
- `400 SYNC_CURSOR_INVALID`: the cursor is corrupt or belongs to another
  stream. Drop it and sync again without `since` (a full refetch).
- `401`: refresh the token and retry the same call.
- If a route is missing (`404` on a planned route) or sync is cut, fall back
  to a full refetch of the list route.

## Cursor

The cursor is opaque: never parse, build or compare it on the client.

Server side it is base64url JSON with a version, the stream name and the
position `(updatedAt, id)` of the last item sent. It is a position, not a
credential, like the history cursor: access is checked on every call before
the cursor is read, and the query stays scoped to the stream, so a
hand-edited cursor can only re-read what the caller may already read. A
cursor from another stream, or anything that does not decode, is `400
SYNC_CURSOR_INVALID`; an outsider gets `404` whatever cursor it sends.

## Guarantees

- **Order.** Items come oldest change first, ordered by `(updatedAt, id)`.
  Rows changed in the same millisecond are split by id, so paging never skips
  or repeats one of them.
- **Monotonic.** A stream's cursor never moves backwards.
- **At least once.** A cursor never goes past the point 5 seconds behind the
  database clock, so a change committed just after the read is not lost.
  Changes in those 5 seconds are sent again next time. A full page that
  reaches into those 5 seconds comes with `hasMore: false`; the rest arrives
  on the next sync.
  Limit: a transaction that stamps a row and commits more than 5 seconds
  later can be missed. Every write to a synced table is a single short
  statement or transaction today; a long-running batch job on these tables
  must keep its transactions short, or the client must full-refetch after it.
- **Tombstones carry no content.** A member who left or was removed
  (`INACTIVE`) and a deleted message come back only as `{ id, deletedAt }`.
  A rename or a new or removed profile picture comes back as a change of
  every active membership of that profile; a former family does not see it. A member's `deletedAt` is the
  time the member left or was removed.
- **Access follows the live rules.** Members: active family member. Messages:
  the same `ConversationAccessPolicy` as history. The group conversation
  needs an active family member; a DM needs an active family member who is
  also an active member of that conversation. A DM archived by a leave or a
  remove stays `404` for the member who left, also after a rejoin (the new
  DM is a new conversation and a new stream); the member who stayed can
  still sync its history. A member who left or was removed gets `404`
  for as long as they are out, even with a valid cursor. After a rejoin the
  group stream opens again and, like group history, includes what was sent
  in between.
- **Messages are sent as history sends them.** A `LOCATION` message carries
  its `location` snapshot and a null `body`, exactly as in
  `GET /conversations/{id}/messages`.
- **Moments.** Access: active family member, like the feed. An edit and a
  changed comment count are changes; a deleted moment is a tombstone. An
  author's rename or new avatar does not resend their moments: take the
  name and the picture version from the members stream.
- **Notifications.** The stream is the caller's own inbox (the profile from
  the token), so there is no `404`; another profile's cursor is rejected
  with `400 SYNC_CURSOR_INVALID`. A new row, a read and a collapsed `GROUP_MESSAGES`
  count are changes. A row the inbox no longer lists is a tombstone: its
  comment, moment or message was deleted, the owner module reported the
  entity deleted, or the caller left or was removed from the row's family.
  After a rejoin that family's rows come back as changes. While the caller
  is out of a family, later deletions there do not reach them. A family
  that is dissolved deletes its rows without tombstones: when a family
  disappears from `GET /families`, drop its cached notifications too. An
  actor's rename does not resend their rows: take the name from the members
  stream.
- **Nothing from before you joined.** The members, messages and moments
  streams never send a tombstone for something removed before the caller's
  current membership began (the join, or the last rejoin), whatever
  position the cursor holds: the cursor is unsigned, so the server does not
  trust it for this. After joining or rejoining a family, sync its streams
  without `since`: a cursor kept from an earlier membership would miss what
  was deleted while the caller was out.
- **Not realtime.** WebSocket hints still tell an open screen to refetch;
  sync is for catching up after being offline.

## How a resource plugs in (server)

1. An `updated_at TIMESTAMPTZ(3)` column with an index on
   `(scope_id, updated_at, id)`, stamped by the `sync_touch_updated_at`
   trigger function (migration `20261211_family_members_updated_at`; a module's
   own migration repeats it with `CREATE OR REPLACE` and the same body) on
   insert and on update of the columns its DTO shows, and a soft delete (`deleted_at` or an inactive status). Hard deletes cannot be
   synced: they leave nothing to send as a tombstone.
2. A read port in the module's `application/` (`listChanges(scope, after,
   limit)`, ordered by `(updated_at, id)`, live rows only when `after` is
   null) and its Prisma adapter.
3. A use case that checks access first, then calls `SyncCursors.read` with
   its stream name and the port; the controller maps the page with
   `toSyncPageDto` (`api/src/shared/sync.dto.ts`).
4. If the list route hides a row because of another table (a deleted target,
   a lost membership), a trigger on that table must touch the row's
   `updated_at`, so the row is read again and sent as a tombstone
   (migration `20261212_sync_moments_notifications`). A hard delete of the
   other row (a profile, or a conversation outside a family dissolution)
   has no trigger today, because nothing in the API does one.
