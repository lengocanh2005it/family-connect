import type { TransactionContext } from "../../../shared/transaction-runner.js";

export const NOTIFICATION_EVENT_TYPES = [
  "MEMBER_JOINED",
  "COMMENT_ADDED",
  "CHECKIN_CREATED",
  "DM_RECEIVED",
  "GROUP_MESSAGES",
  "HELP_REQUESTED",
] as const;
export type NotificationEventType = (typeof NOTIFICATION_EVENT_TYPES)[number];

export const NOTIFICATION_ENTITY_TYPES = [
  "PROFILE",
  "COMMENT",
  "CHECKIN",
  "MESSAGE",
  "CONVERSATION",
] as const;
export type NotificationEntityType = (typeof NOTIFICATION_ENTITY_TYPES)[number];

// The entity an event is about is fixed by its type, so callers cannot mix them up.
export const ENTITY_TYPE_BY_EVENT: Record<
  NotificationEventType,
  NotificationEntityType
> = {
  MEMBER_JOINED: "PROFILE",
  COMMENT_ADDED: "COMMENT",
  CHECKIN_CREATED: "CHECKIN",
  DM_RECEIVED: "MESSAGE",
  GROUP_MESSAGES: "CONVERSATION",
  HELP_REQUESTED: "MESSAGE",
};

export type NotifyCommand = {
  type: NotificationEventType;
  familyId: string;
  /** The member who caused the event. Never notified about their own action. */
  actorId: string;
  /** See ENTITY_TYPE_BY_EVENT: joined profile, comment, check-in, message or group conversation id. */
  entityId: string;
  /** What the app opens when the entity lives inside another one: the moment of a comment, the conversation of a DM or of a help message. */
  parentId?: string;
  /** Omit to notify every active member of the family except the actor. */
  recipientIds?: readonly string[];
  /**
   * Extra dedup discriminator when the same (type, entityId) legitimately
   * happens again: a member who left and rejoins is announced per claim, so
   * the claim passes its invite id.
   */
  dedupKeySuffix?: string;
  /** Defaults to the server clock. */
  occurredAt?: Date;
};

/** One inbox row that `notify` created or collapsed another event into. */
export type NotifiedRecipient = { recipientId: string; notificationId: string };

/**
 * Application port other modules call to write inbox notifications (F19).
 * Recipients who are not active members of the family are dropped.
 * See docs/contracts/notification-port.md.
 */
export abstract class NotificationPort {
  /**
   * Records one notification per recipient. Replaying the same (type, entityId)
   * is a no-op, except GROUP_MESSAGES, which bumps the count and latest time of
   * the recipient's unread row for that conversation. HELP_REQUESTED (a help
   * message in the family chat, F20) is one row per message and never joins
   * that collapsed row, so it stands out in the inbox.
   *
   * Returns the rows it created or collapsed into (none for a deduplicated
   * replay). After your write commits, publish a `notification.created` hint
   * to each one (docs/contracts/realtime-hints.md).
   */
  abstract notify(
    command: NotifyCommand,
    transaction?: TransactionContext
  ): Promise<NotifiedRecipient[]>;

  /**
   * The recipient opened a conversation (group chat or DM): marks their unread
   * rows about it read. A read GROUP_MESSAGES row is closed, so the next
   * message starts a new row. Chat calls this; it never fails for a
   * conversation without notifications.
   */
  abstract conversationRead(
    recipientId: string,
    conversationId: string,
    transaction?: TransactionContext
  ): Promise<void>;

  /** Removes notifications whose entity or parent was deleted, so the inbox never points at it. */
  abstract entityDeleted(
    entityId: string,
    transaction?: TransactionContext
  ): Promise<void>;
}
