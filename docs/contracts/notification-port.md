# NotificationPort (F19, W2-B7)

How other modules write inbox notifications (W2-B7), and the inbox API the app reads them with (W3-B1, see [Inbox API](#inbox-api-w3-b1)).

## Wire it

```ts
// your-module.module.ts
imports: [NotificationsModule], // src/modules/notifications/notifications.module.ts

// your use case (application layer)
import { NotificationPort } from "../../notifications/application/notification.port.js";
constructor(private readonly notifications: NotificationPort) {}
```

Only import `notification.port.ts`. Never import the notifications infrastructure. In unit tests, pass a fake: `{ notify: jest.fn().mockResolvedValue([]), conversationRead: jest.fn(), entityDeleted: jest.fn() }`.

## Call it

Call `notify` **after** the entity is really created, and not again on an idempotent replay that returned the existing entity. Pass your transaction (`TransactionContext`) as the second argument when you have one, so the notification commits or rolls back with your write.

| Event | Caller | `entityId` | `parentId` | `recipientIds` |
|---|---|---|---|---|
| `MEMBER_JOINED` | family (invite claim) | the profile that joined | — | omit (whole family) |
| `COMMENT_ADDED` | moments (W2-T5) | the comment | the moment | the moment author (+ others you choose) |
| `CHECKIN_CREATED` | check-in | the check-in | — | omit, or the members who can see it |
| `DM_RECEIVED` | chat | the message | the conversation | the other member |
| `GROUP_MESSAGES` | chat | the group conversation | — | omit (whole family) |
| `HELP_REQUESTED` | chat (a HELP message, F20) | the message | the group conversation | omit (whole family) |

```ts
await this.notifications.notify(
  {
    type: "COMMENT_ADDED",
    familyId,
    actorId: authorId,
    entityId: comment.id,
    parentId: moment.id,
    recipientIds: [moment.authorId],
  },
  transaction
);
```

`actorId` is the member who acted. `occurredAt` is optional (defaults to the server clock).

`notify` returns the inbox rows it created or collapsed another event into, as `{ recipientId, notificationId }[]`; a deduplicated replay returns none. After your write commits, send each one a `notification.created` hint ([realtime hints](realtime-hints.md)) with `HintPublisher.publishToProfiles([recipientId], { type: "notification.created", notificationId, occurredAt })`. Do not publish inside your transaction: a rollback would leave a hint for a row that does not exist.

Chat is the first caller that does both (`SendMessageUseCase`): the message is stored first, then the inbox rows and hints are written best effort. A failure there is logged and never fails the send, and a retried send (same `clientMessageId`) writes nothing more.

## Guarantees

- **Never the actor, never an outsider.** Rows are written only for **active** members of `familyId`, minus `actorId`. Passing anyone else is not an error; they are dropped.
- **Dedup.** The key is (recipient, event type, entity): a unique index on `(recipient_id, dedup_key)` with `dedup_key = "<event_type>:<entity_id>"`. Replaying the same event, even concurrently, leaves one row. When the same (type, entity) legitimately happens again, the caller passes `dedupKeySuffix` (e.g. `MEMBER_JOINED` on a rejoin uses the new invite id) and the key becomes `"<event_type>:<entity_id>:<suffix>"`.
- **Group chat collapse.** `GROUP_MESSAGES` keeps one unread row per recipient per conversation: each call adds 1 to `count` and keeps the latest `latest_at`; `actor_id` is the sender of that latest event (an older event arriving late does not replace it). When the recipient opens the chat, the app calls `POST /v1/conversations/{id}/read` (`204`, idempotent; a conversation the caller may not read answers `404`), and chat calls `conversationRead(recipientId, conversationId, transaction?)`: it marks the recipient's unread rows whose `entity_id` or `parent_id` is that conversation read (the group row, or the DMs in a direct chat) and clears the group row's `dedup_key`, so the next message starts a new row. Marking the row read from the inbox does the same.
- **Help messages stand alone.** `HELP_REQUESTED` is one row per help message and never joins the `GROUP_MESSAGES` row, so it does not disappear into "5 new messages". It dedups on the message like every other event, and opening the chat marks it read through `conversationRead` (its `parent_id` is the conversation). It is an inbox row like the others, not an emergency alert.
- **Deleted targets.** The inbox skips a row whose target is gone: a comment (or its moment), a message or a conversation that is deleted or soft-deleted (`deleted_at`), or a deleted profile. A message in a conversation the recipient has left (an archived DM, `conversation_members.left_at`) is skipped the same way, also after they rejoin the family. It checks at read time, so it works even without the call below. Check-ins have a table (`checkins`) but no delete endpoint yet: when one is added, it **must** call `entityDeleted`. When you delete something that may have notifications (comment, moment, check-in, message, conversation), call `entityDeleted(id, transaction)`. It removes rows whose `entity_id` **or** `parent_id` is that id from the inbox (a soft delete, `deleted_at`, so `GET /notifications/changes` can send them as tombstones; the rows of a recipient who has left the family are deleted for good, so that recipient is not told about it). Rows also go away with the family or the recipient (FK cascade).

## Table `notifications`

`id`, `recipient_id`, `family_id`, `event_type`, `entity_type` (fixed by the event: `PROFILE`, `COMMENT`, `CHECKIN`, `MESSAGE`, `CONVERSATION`), `entity_id`, `parent_id?`, `actor_id?`, `count`, `latest_at`, `read_at?`, `created_at`, `dedup_key?`.

## Inbox API (W3-B1)

Swagger tag `notifications` is the source of truth. All routes need the usual `Authorization` and client headers, and only ever touch the caller's own rows.

| Route | Answer |
|---|---|
| `GET /v1/notifications?limit=20&cursor=` | `200 { items: Notification[], nextCursor: string \| null }`, newest first by (`latestAt`, `id`). `limit` 1–50 (default 20). Bad `limit`/`cursor` → `400 VALIDATION_FAILED`. |
| `GET /v1/notifications/unread-count` | `200 { count }`: unread rows the list would show (a collapsed group row counts once). |
| `POST /v1/notifications/:id/read` | `204`, idempotent. Not the caller's row (another user's, a family they left, a deleted target, or no such id) → `404 NOT_FOUND`. |
| `POST /v1/notifications/read-all` | `204`, idempotent. |

`Notification`: `id`, `familyId`, `type` (event type), `entityType`, `entityId`, `parentId?`, `actorId?`, `actorDisplayName?`, `count`, `latestAt`, `readAt?`, `createdAt` (ISO-8601 UTC).

What the app opens: `MEMBER_JOINED` → the family members (`entityId` is the profile); `COMMENT_ADDED` → the moment `parentId`; `CHECKIN_CREATED` → the check-in `entityId`; `DM_RECEIVED` → the conversation `parentId`; `GROUP_MESSAGES` → the conversation `entityId`, showing `count` ("5 new messages in the family chat").

Rows from a family the caller has left are hidden. An unread `GROUP_MESSAGES` row changes in place (`count`, `latestAt`, `actorId`) and moves to the top, so when the `notification.created` hint arrives ([realtime hints](realtime-hints.md)), refetch the first page rather than appending.
