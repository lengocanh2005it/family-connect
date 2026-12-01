import { randomUUID } from "node:crypto";
import type { Clock } from "../../../shared/clock.js";
import type {
  InboxItem,
  InboxPosition,
  NotificationInboxRepository,
} from "./notification-inbox.repository.js";
import type {
  NotificationRepository,
  NotificationWrite,
  RecordedNotification,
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

const newestFirst = (a: InboxPosition, b: InboxPosition) =>
  b.latestAt.getTime() - a.latestAt.getTime() || b.id.localeCompare(a.id);

// In-memory twin of PrismaNotificationRepository: same membership filter and unique (recipient, dedupKey).
export class InMemoryNotificationRepository
  implements NotificationRepository, NotificationInboxRepository
{
  readonly rows: StoredNotification[] = [];
  /** familyId -> active member ids */
  readonly members = new Map<string, string[]>();
  readonly displayNames = new Map<string, string>();

  async record(write: NotificationWrite): Promise<RecordedNotification[]> {
    const { recipientIds, collapse, ...row } = write;
    const recorded: RecordedNotification[] = [];
    const active = this.members.get(write.familyId) ?? [];
    const recipients = active.filter(
      (id) => id !== write.actorId && (recipientIds ?? active).includes(id)
    );
    for (const recipientId of recipients) {
      const existing = this.rows.find(
        (r) => r.recipientId === recipientId && r.dedupKey === write.dedupKey
      );
      if (!existing) {
        const id = randomUUID();
        this.rows.push({
          ...row,
          id,
          recipientId,
          count: 1,
          readAt: null,
          createdAt: write.latestAt,
        });
        recorded.push({ id, recipientId });
      } else if (collapse) {
        existing.count += 1;
        existing.actorId = write.actorId;
        if (write.latestAt > existing.latestAt)
          existing.latestAt = write.latestAt;
        recorded.push({ id: existing.id, recipientId });
      }
    }
    return recorded;
  }

  async deleteForEntity(
    entityId: string,
    _transaction?: unknown,
    exceptRecipientId?: string
  ): Promise<void> {
    for (let i = this.rows.length - 1; i >= 0; i--) {
      const row = this.rows[i];
      if (row.recipientId === exceptRecipientId) continue;
      if (row.entityId === entityId || row.parentId === entityId)
        this.rows.splice(i, 1);
    }
  }

  private visible(recipientId: string) {
    return this.rows.filter(
      (r) =>
        r.recipientId === recipientId &&
        (this.members.get(r.familyId) ?? []).includes(recipientId)
    );
  }

  private read(row: StoredNotification, now: Date) {
    if (row.readAt) return;
    row.readAt = now;
    if (row.eventType === "GROUP_MESSAGES") row.dedupKey = null;
  }

  async list(
    recipientId: string,
    limit: number,
    after: InboxPosition | null
  ): Promise<InboxItem[]> {
    return this.visible(recipientId)
      .filter((r) => !after || newestFirst(r, after) > 0)
      .sort(newestFirst)
      .slice(0, limit)
      .map(({ recipientId: _r, dedupKey: _d, ...item }) => ({
        ...item,
        actorDisplayName: item.actorId
          ? (this.displayNames.get(item.actorId) ?? null)
          : null,
      }));
  }

  async markRead(recipientId: string, id: string, now: Date) {
    const row = this.visible(recipientId).find((r) => r.id === id);
    if (row) this.read(row, now);
    return row !== undefined;
  }

  async markAllRead(recipientId: string, now: Date): Promise<void> {
    this.visible(recipientId).forEach((r) => this.read(r, now));
  }

  async markConversationRead(
    recipientId: string,
    conversationId: string,
    now: Date
  ): Promise<void> {
    this.visible(recipientId)
      .filter(
        (r) => r.entityId === conversationId || r.parentId === conversationId
      )
      .forEach((r) => this.read(r, now));
  }

  async countUnread(recipientId: string): Promise<number> {
    return this.visible(recipientId).filter((r) => !r.readAt).length;
  }
}

export class FixedClock implements Clock {
  constructor(public current = new Date("2026-12-01T08:00:00Z")) {}
  now(): Date {
    return this.current;
  }
}
