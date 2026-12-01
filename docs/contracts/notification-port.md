# NotificationPort (F19, W2-B7)

How other modules write inbox notifications. The inbox API (W3-B1) is in Swagger under the `notifications` tag: `GET /v1/notifications` (cursor, newest first), `GET /v1/notifications/unread-count`, `POST /v1/notifications/{id}/read`, `POST /v1/notifications/read-all`.

## Wire it

```ts
// your-module.module.ts
imports: [NotificationsModule], // src/modules/notifications/notifications.module.ts

// your use case (application layer)
import { NotificationPort } from "../../notifications/application/notification.port.js";
constructor(private readonly notifications: NotificationPort) {}
```

Only import `notification.port.ts`. Never import the notifications infrastructure. In unit tests, pass a fake: `{ notify: jest.fn(), conversationOpened: jest.fn(), entityDeleted: jest.fn() }`.

## Call it

Call `notify` **after** the entity is really created, and not again on an idempotent replay that returned the existing entity. Pass your transaction (`TransactionContext`) as the second argument when you have one, so the notification commits or rolls back with your write.

| Event | Caller | `entityId` | `parentId` | `recipientIds` |
|---|---|---|---|---|
| `MEMBER_JOINED` | family (invite claim) | the profile that joined | — | omit (whole family) |
| `COMMENT_ADDED` | moments (W2-T5) | the comment | the moment | the moment author (+ others you choose) |
| `CHECKIN_CREATED` | check-in | the check-in | — | omit, or the members who can see it |
| `DM_RECEIVED` | chat | the message | the conversation | the other member |
| `GROUP_MESSAGES` | chat | the group conversation | — | omit (whole family) |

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

## Guarantees

- **Never the actor, never an outsider.** Rows are written only for **active** members of `familyId`, minus `actorId`. Passing anyone else is not an error; they are dropped.
- **Dedup.** The key is (recipient, event type, entity): a unique index on `(recipient_id, dedup_key)` with `dedup_key = "<event_type>:<entity_id>"`. Replaying the same event, even concurrently, leaves one row.
- **Group chat collapse.** `GROUP_MESSAGES` keeps one unread row per recipient per conversation: each call adds 1 to `count` and keeps the latest `latest_at`; `actor_id` is the sender of that latest event (an older event arriving late does not replace it). Reading the row (opening the chat, or marking it read in the Inbox) clears its `dedup_key`, so the next message starts a new row.
- **Opening a chat.** When a member opens a conversation (group or DM), chat calls `conversationOpened(memberId, conversationId, transaction?)`. Every unread row whose entity or parent is that conversation becomes read.
- **Deleted targets.** When you delete something that may have notifications (comment, moment, check-in, message, conversation), call `entityDeleted(id, transaction)`. It soft-deletes rows whose `entity_id` **or** `parent_id` is that id (`deleted_at`, so sync can send a tombstone) and releases their dedup key. The Inbox never shows them. Rows also go away with the family or the recipient (FK cascade).
- **Realtime hint.** After the write commits (your transaction, if you passed one), each recipient whose row was created or collapsed gets `notification.created` with the row id on their profile room ([realtime hints](realtime-hints.md)). A dedup no-op sends nothing.
- **Chat.** Chat calls `notify` inside the send transaction, so a failed write is retried with the message. Reading the first page of `GET /v1/conversations/{id}/messages`, or any page of `GET /v1/conversations/{id}/messages/changes` (how an open chat catches up), counts as opening the conversation, after the membership check. It only marks rows read and sends no hint, so it costs one indexed update and is a no-op when nothing is unread.

## Table `notifications`

`id`, `recipient_id`, `family_id`, `event_type`, `entity_type` (fixed by the event: `PROFILE`, `COMMENT`, `CHECKIN`, `MESSAGE`, `CONVERSATION`), `entity_id`, `parent_id?`, `actor_id?`, `count`, `latest_at`, `read_at?`, `created_at`, `dedup_key?`.
