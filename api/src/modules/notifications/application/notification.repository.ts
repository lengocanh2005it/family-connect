import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type {
  NotificationEntityType,
  NotificationEventType,
  NotifiedRecipient,
} from "./notification.port.js";

export type NotificationWrite = {
  familyId: string;
  actorId: string;
  eventType: NotificationEventType;
  entityType: NotificationEntityType;
  entityId: string;
  parentId: string | null;
  /** null = every active member of the family. */
  recipientIds: readonly string[] | null;
  latestAt: Date;
  dedupKey: string;
  /** true: bump count and latest time of the existing unread row. false: keep the first row. */
  collapse: boolean;
};

export type InboxRow = {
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

/** Keyset position in newest-first order: rows strictly after (latestAt, id). */
export type InboxPosition = { latestAt: Date; id: string };

export abstract class NotificationRepository {
  // Writes only for active members of the family, never for the actor,
  // and at most one row per (recipient, dedupKey). Returns the rows it
  // inserted or collapsed into; a deduplicated replay returns none.
  abstract record(
    write: NotificationWrite,
    transaction?: TransactionContext
  ): Promise<NotifiedRecipient[]>;

  abstract deleteForEntity(
    entityId: string,
    transaction?: TransactionContext
  ): Promise<void>;

  // list, countUnread and markRead see only the recipient's visible rows: their
  // own, from families they are still an active member of, whose target still
  // exists. markAllRead and markConversationRead mark every unread row of the
  // recipient (hidden ones too, which is harmless and keeps them cheap).

  /** Newest first by (latestAt, id). */
  abstract list(
    recipientId: string,
    limit: number,
    after: InboxPosition | null
  ): Promise<InboxRow[]>;

  abstract countUnread(recipientId: string): Promise<number>;

  /** false when no such row is visible to the recipient. Reading again is a no-op that returns true. */
  abstract markRead(
    recipientId: string,
    id: string,
    now: Date
  ): Promise<boolean>;

  abstract markAllRead(recipientId: string, now: Date): Promise<void>;

  /** Reads rows whose entity or parent is the conversation. */
  abstract markConversationRead(
    recipientId: string,
    conversationId: string,
    now: Date,
    transaction?: TransactionContext
  ): Promise<void>;
}
