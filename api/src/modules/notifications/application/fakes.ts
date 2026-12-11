import type { Clock } from "../../../shared/clock.js";
import type { NotifiedRecipient } from "./notification.port.js";
import type {
  InboxPosition,
  InboxRow,
  NotificationRepository,
  NotificationWrite,
} from "./notification.repository.js";

export type StoredNotification = Omit<
  NotificationWrite,
  "recipientIds" | "collapse" | "dedupKey"
> & {
  id: string;
  recipientId: string;
  count: number;
  readAt: Date | null;
  createdAt: Date;
  dedupKey: string | null;
};

// In-memory twin of PrismaNotificationRepository: same membership filter and unique (recipient, dedupKey).
export class InMemoryNotificationRepository implements NotificationRepository {
  readonly rows: StoredNotification[] = [];
  /** familyId -> active member ids */
  readonly members = new Map<string, string[]>();
  private nextId = 1;

  async record(write: NotificationWrite): Promise<NotifiedRecipient[]> {
    const notified: NotifiedRecipient[] = [];
    const { recipientIds, collapse, ...row } = write;
    const active = this.members.get(write.familyId) ?? [];
    const recipients = active.filter(
      (id) => id !== write.actorId && (recipientIds ?? active).includes(id)
    );
    for (const recipientId of recipients) {
      const existing = this.rows.find(
        (r) => r.recipientId === recipientId && r.dedupKey === write.dedupKey
      );
      if (!existing) {
        const id = `00000000-0000-4000-8000-${String(this.nextId++).padStart(12, "0")}`;
        notified.push({ recipientId, notificationId: id });
        this.rows.push({
          ...row,
          id,
          recipientId,
          count: 1,
          readAt: null,
          createdAt: write.latestAt,
        });
      } else if (collapse) {
        notified.push({ recipientId, notificationId: existing.id });
        existing.count += 1;
        existing.actorId = write.actorId;
        if (write.latestAt > existing.latestAt)
          existing.latestAt = write.latestAt;
      }
    }
    return notified;
  }

  async deleteForEntity(entityId: string): Promise<void> {
    for (let i = this.rows.length - 1; i >= 0; i--) {
      const row = this.rows[i];
      if (row.entityId === entityId || row.parentId === entityId)
        this.rows.splice(i, 1);
    }
  }

  // Inbox side. The fake has no target tables, so "target deleted" is covered by the integration test.
  async list(
    recipientId: string,
    limit: number,
    after: InboxPosition | null
  ): Promise<InboxRow[]> {
    const newestFirst = (a: StoredNotification, b: StoredNotification) =>
      b.latestAt.getTime() - a.latestAt.getTime() || (b.id > a.id ? 1 : -1);
    return this.visible(recipientId)
      .filter(
        (r) =>
          !after ||
          r.latestAt < after.latestAt ||
          (r.latestAt.getTime() === after.latestAt.getTime() && r.id < after.id)
      )
      .sort(newestFirst)
      .slice(0, limit)
      .map((r) => ({
        id: r.id,
        familyId: r.familyId,
        eventType: r.eventType,
        entityType: r.entityType,
        entityId: r.entityId,
        parentId: r.parentId,
        actorId: r.actorId,
        actorDisplayName: null,
        count: r.count,
        latestAt: r.latestAt,
        readAt: r.readAt,
        createdAt: r.createdAt,
      }));
  }

  async countUnread(recipientId: string): Promise<number> {
    return this.visible(recipientId).filter((r) => !r.readAt).length;
  }

  async markRead(recipientId: string, id: string, now: Date) {
    const rows = this.visible(recipientId).filter((r) => r.id === id);
    this.read(rows, now);
    return rows.length > 0;
  }

  async markAllRead(recipientId: string, now: Date): Promise<void> {
    this.read(
      this.rows.filter((r) => r.recipientId === recipientId),
      now
    );
  }

  async markConversationRead(
    recipientId: string,
    conversationId: string,
    now: Date
  ): Promise<void> {
    this.read(
      this.rows.filter(
        (r) =>
          r.recipientId === recipientId &&
          (r.entityId === conversationId || r.parentId === conversationId)
      ),
      now
    );
  }

  private visible(recipientId: string): StoredNotification[] {
    return this.rows.filter(
      (r) =>
        r.recipientId === recipientId &&
        (this.members.get(r.familyId) ?? []).includes(recipientId)
    );
  }

  // Reading a group chat row releases its dedup key, so the next message opens a new row.
  private read(rows: StoredNotification[], now: Date): void {
    for (const row of rows.filter((r) => !r.readAt)) {
      row.readAt = now;
      if (row.eventType === "GROUP_MESSAGES") row.dedupKey = null;
    }
  }
}

export class FixedClock implements Clock {
  constructor(public current = new Date("2026-12-01T08:00:00Z")) {}
  now(): Date {
    return this.current;
  }
}
