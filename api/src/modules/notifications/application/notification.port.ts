import type { TransactionContext } from "../../../shared/transaction-runner.js";

export const NOTIFICATION_EVENT_TYPES = [
  "MEMBER_JOINED",
  "COMMENT_ADDED",
  "CHECKIN_CREATED",
  "DM_RECEIVED",
  "GROUP_MESSAGES",
] as const;
export type NotificationEventType = (typeof NOTIFICATION_EVENT_TYPES)[number];

export type NotificationEntityType =
  "PROFILE" | "COMMENT" | "CHECKIN" | "MESSAGE" | "CONVERSATION";

// The entity an event is about is fixed by its type, so callers cannot mix them up.
export const ENTITY_TYPE_BY_EVENT: Record<
  NotificationEventType,
  NotificationEntityType
> = {
  // Stored value only: the entity is the membership (see notification-port.md).
  MEMBER_JOINED: "PROFILE",
  COMMENT_ADDED: "COMMENT",
  CHECKIN_CREATED: "CHECKIN",
  DM_RECEIVED: "MESSAGE",
  GROUP_MESSAGES: "CONVERSATION",
};

export type NotifyCommand = {
  type: NotificationEventType;
  familyId: string;
  /** The member who caused the event. Never notified about their own action. */
  actorId: string;
  /** Membership id (family-scoped UUIDv5), comment, check-in, message or group conversation id. */
  entityId: string;
  /** What the app opens when the entity lives inside another one: the moment of a comment, the conversation of a DM. */
  parentId?: string;
  /** Omit to notify every active member of the family except the actor. */
  recipientIds?: readonly string[];
  /** Defaults to the server clock. */
  occurredAt?: Date;
};

/**
 * Application port other modules call to write inbox notifications (F19).
 * Recipients who are not active members of the family are dropped.
 * See docs/contracts/notification-port.md.
 */
export type EntityDeletedOptions = { exceptRecipientId?: string };

export abstract class NotificationPort {
  /**
   * Records one notification per recipient. Replaying the same (type, entityId)
   * is a no-op, except GROUP_MESSAGES, which bumps the count and latest time of
   * the recipient's unread row for that conversation.
   */
  abstract notify(
    command: NotifyCommand,
    transaction?: TransactionContext
  ): Promise<void>;

  /**
   * Chat calls this when the recipient opens a conversation: their notifications
   * for it (the GROUP_MESSAGES row, DMs inside it) become read, and the next
   * group message starts a new row.
   */
  abstract conversationOpened(
    recipientId: string,
    conversationId: string,
    transaction?: TransactionContext
  ): Promise<void>;

  /**
   * Removes notifications whose entity or parent was deleted, so the inbox
   * never points at it. With `exceptRecipientId`, that recipient keeps theirs:
   * used when the entity is hidden from everyone but them (a place turned
   * PRIVATE stays visible to its creator).
   */
  abstract entityDeleted(
    entityId: string,
    transaction?: TransactionContext,
    options?: EntityDeletedOptions
  ): Promise<void>;
}
