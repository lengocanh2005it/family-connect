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

| Event | Caller | `entityType` | `entityId` | `parentId` | `actorId` | `recipientIds` |
|---|---|---|---|---|---|---|
| `MEMBER_JOINED` | family (invite claim) | `PROFILE` (stored value, see below) | the **membership**: `membershipEntityId(familyId, profileId)`, a UUIDv5 of `familyId:profileId` | the family | the profile that joined | omit (whole family) |
| `COMMENT_ADDED` | moments (W2-T5) | `COMMENT` | the comment | the moment | the commenter | the moment author (+ others you choose) |
| `CHECKIN_CREATED` | check-in | `CHECKIN` | the check-in | — | the member who checked in | omit, or the members who can see it |
| `DM_RECEIVED` | chat | `MESSAGE` | the message | the conversation | the sender | the other member |
| `GROUP_MESSAGES` | chat | `CONVERSATION` | the group conversation | — | the latest sender | omit (whole family) |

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
- **`MEMBER_JOINED` is per family.** Its entity is the membership, not the profile, because one person can join several families. `family_members` has a composite key and no id column, so the family module derives a stable id: `membershipEntityId(familyId, profileId)` (UUIDv5, fixed namespace, `api/src/modules/family/application/membership-entity-id.ts`). Joining a second family that a member shares with the joiner notifies that member again. Rejoining the **same** family produces the same entity, so only members who were never told get a row. `entity_type` stays `PROFILE` because it is a database enum and adding a value needs a migration. The app must use `actorId` (who joined) and `parentId` (which family) and must not resolve `entityId` as a profile.
- **Group chat collapse.** `GROUP_MESSAGES` keeps one unread row per recipient per conversation: each call adds 1 to `count`, sets the actor and keeps the latest `latest_at`. Reading the row (opening the chat, or marking it read in the Inbox) clears its `dedup_key`, so the next message starts a new row.
- **Opening a chat.** When a member opens a conversation (group or DM), chat calls `conversationOpened(memberId, conversationId, transaction?)`. Every unread row whose entity or parent is that conversation becomes read.
- **Deleted targets.** When you delete something that may have notifications (comment, moment, check-in, message, conversation), call `entityDeleted(id, transaction)`. It removes rows whose `entity_id` **or** `parent_id` is that id. Rows also go away with the family or the recipient (FK cascade).
- **Hidden targets.** When something stays but only one member may still see it, call `entityDeleted(id, transaction, { exceptRecipientId })`: everyone else's rows are removed, that recipient keeps theirs. Places use it when a SHARED place turns PRIVATE: the check-in notifications at that place are removed for everyone but the place creator.
- **Realtime hint.** After the write commits (your transaction, if you passed one), each recipient whose row was created or collapsed gets `notification.created` with the row id on their profile room ([realtime hints](realtime-hints.md)). A dedup no-op sends nothing.
- **Chat.** Chat calls `notify` inside the send transaction, so a failed write is retried with the message. Reading the first page of `GET /v1/conversations/{id}/messages`, or any page of `GET /v1/conversations/{id}/messages/changes` (how an open chat catches up), counts as opening the conversation, after the membership check. It only marks rows read and sends no hint, so it costs one indexed update and is a no-op when nothing is unread.

## Table `notifications`

`id`, `recipient_id`, `family_id`, `event_type`, `entity_type` (fixed by the event: `PROFILE`, `COMMENT`, `CHECKIN`, `MESSAGE`, `CONVERSATION`), `entity_id`, `parent_id?`, `actor_id?`, `count`, `latest_at`, `read_at?`, `created_at`, `dedup_key?`.
