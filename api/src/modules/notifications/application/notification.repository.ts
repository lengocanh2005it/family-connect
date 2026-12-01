import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type {
  NotificationEntityType,
  NotificationEventType,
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

/** A row that was inserted or collapsed into; dedup no-ops are left out. */
export type RecordedNotification = { id: string; recipientId: string };

export abstract class NotificationRepository {
  // Writes only for active members of the family, never for the actor,
  // and at most one row per (recipient, dedupKey).
  abstract record(
    write: NotificationWrite,
    transaction?: TransactionContext
  ): Promise<RecordedNotification[]>;

  abstract deleteForEntity(
    entityId: string,
    transaction?: TransactionContext,
    exceptRecipientId?: string
  ): Promise<void>;
}
