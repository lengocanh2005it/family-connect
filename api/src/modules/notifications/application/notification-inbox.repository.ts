import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type {
  NotificationEntityType,
  NotificationEventType,
} from "./notification.port.js";

export type InboxItem = {
  id: string;
  familyId: string;
  eventType: NotificationEventType;
  entityType: NotificationEntityType;
  entityId: string;
  parentId: string | null;
  actorId: string | null;
  actorDisplayName: string | null;
  count: number;
  latestAt: Date;
  readAt: Date | null;
  createdAt: Date;
};

/** Keyset position: rows strictly older than (latestAt, id) in newest-first order. */
export type InboxPosition = { latestAt: Date; id: string };

// Every method is scoped to the recipient, and only to families where they are still an active member.
export abstract class NotificationInboxRepository {
  abstract list(
    recipientId: string,
    limit: number,
    after: InboxPosition | null
  ): Promise<InboxItem[]>;

  /** false when the notification does not exist for this recipient. */
  abstract markRead(
    recipientId: string,
    id: string,
    now: Date
  ): Promise<boolean>;

  abstract markAllRead(recipientId: string, now: Date): Promise<void>;

  abstract markConversationRead(
    recipientId: string,
    conversationId: string,
    now: Date,
    transaction?: TransactionContext
  ): Promise<void>;

  abstract countUnread(recipientId: string): Promise<number>;
}
