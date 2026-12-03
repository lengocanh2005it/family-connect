import type { Clock } from "../../../shared/clock.js";
import type {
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
  dedupKey: string | null;
};

// In-memory twin of PrismaNotificationRepository: same membership filter and unique (recipient, dedupKey).
export class InMemoryNotificationRepository implements NotificationRepository {
  readonly rows: StoredNotification[] = [];
  /** familyId -> active member ids */
  readonly members = new Map<string, string[]>();
  private nextId = 1;

  async record(write: NotificationWrite): Promise<void> {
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
        this.rows.push({
          ...row,
          id: `n${this.nextId++}`,
          recipientId,
          count: 1,
          readAt: null,
        });
      } else if (collapse) {
        existing.count += 1;
        existing.actorId = write.actorId;
        if (write.latestAt > existing.latestAt)
          existing.latestAt = write.latestAt;
      }
    }
  }

  async deleteForEntity(entityId: string): Promise<void> {
    for (let i = this.rows.length - 1; i >= 0; i--) {
      const row = this.rows[i];
      if (row.entityId === entityId || row.parentId === entityId)
        this.rows.splice(i, 1);
    }
  }
}

export class FixedClock implements Clock {
  constructor(public current = new Date("2026-12-01T08:00:00Z")) {}
  now(): Date {
    return this.current;
  }
}
