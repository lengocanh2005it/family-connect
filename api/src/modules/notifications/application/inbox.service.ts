import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import {
  InboxPosition,
  InboxRow,
  NotificationRepository,
} from "./notification.repository.js";

export type InboxPage = { items: InboxRow[]; nextCursor: string | null };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

// Opaque to clients: base64url of {"t": latestAt ISO, "id": row id}, like the moments feed.
export function encodeInboxCursor({ latestAt, id }: InboxPosition): string {
  return Buffer.from(
    JSON.stringify({ t: latestAt.toISOString(), id })
  ).toString("base64url");
}

export function decodeInboxCursor(cursor: string): InboxPosition {
  try {
    const { t, id } = JSON.parse(
      Buffer.from(cursor, "base64url").toString("utf8")
    ) as { t?: unknown; id?: unknown };
    const latestAt = new Date(typeof t === "string" ? t : Number.NaN);
    if (typeof id === "string" && UUID.test(id) && !Number.isNaN(+latestAt))
      return { latestAt, id };
  } catch {
    // Not base64url JSON: same answer as a bad shape.
  }
  throw new ValidationError("Invalid cursor");
}

/** The caller's own inbox (F19). Every method is scoped to `recipientId`. */
@Injectable()
export class InboxService {
  constructor(
    private readonly notifications: NotificationRepository,
    private readonly clock: Clock
  ) {}

  async list(
    recipientId: string,
    limit: number,
    cursor?: string
  ): Promise<InboxPage> {
    const after = cursor ? decodeInboxCursor(cursor) : null;
    const rows = await this.notifications.list(recipientId, limit + 1, after);
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    return {
      items,
      nextCursor: rows.length > limit && last ? encodeInboxCursor(last) : null,
    };
  }

  unreadCount(recipientId: string): Promise<number> {
    return this.notifications.countUnread(recipientId);
  }

  async markRead(recipientId: string, id: string): Promise<void> {
    // Another user's notification is indistinguishable from a missing one.
    if (!(await this.notifications.markRead(recipientId, id, this.clock.now())))
      throw new NotFoundError("Not found");
  }

  markAllRead(recipientId: string): Promise<void> {
    return this.notifications.markAllRead(recipientId, this.clock.now());
  }
}
