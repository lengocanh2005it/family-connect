import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import {
  InboxItem,
  InboxPosition,
  NotificationInboxRepository,
} from "./notification-inbox.repository.js";

export type InboxPage = { items: InboxItem[]; nextCursor: string | null };

// Opaque to clients (docs/srs/06-api-versioning.md): base64url of "<latestAt ISO>|<id>".
export const inboxCursor = {
  encode: ({ latestAt, id }: InboxPosition): string =>
    Buffer.from(`${latestAt.toISOString()}|${id}`).toString("base64url"),
  decode(cursor: string): InboxPosition {
    const [iso, id, extra] = Buffer.from(cursor, "base64url")
      .toString()
      .split("|");
    const latestAt = new Date(iso);
    const uuid =
      /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
    if (
      extra !== undefined ||
      Number.isNaN(latestAt.getTime()) ||
      !uuid.test(id ?? "")
    )
      throw new ValidationError("Invalid cursor");
    return { latestAt, id };
  },
};

@Injectable()
export class ListNotificationsUseCase {
  constructor(private readonly inbox: NotificationInboxRepository) {}

  async execute(
    recipientId: string,
    limit: number,
    cursor?: string
  ): Promise<InboxPage> {
    const after = cursor ? inboxCursor.decode(cursor) : null;
    const rows = await this.inbox.list(recipientId, limit + 1, after);
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    return {
      items,
      nextCursor: rows.length > limit && last ? inboxCursor.encode(last) : null,
    };
  }
}

@Injectable()
export class MarkNotificationReadUseCase {
  constructor(
    private readonly inbox: NotificationInboxRepository,
    private readonly clock: Clock
  ) {}

  async execute(recipientId: string, id: string): Promise<void> {
    // Someone else's notification is indistinguishable from a missing one.
    if (!(await this.inbox.markRead(recipientId, id, this.clock.now())))
      throw new NotFoundError("Not found");
  }
}

@Injectable()
export class MarkAllNotificationsReadUseCase {
  constructor(
    private readonly inbox: NotificationInboxRepository,
    private readonly clock: Clock
  ) {}

  execute(recipientId: string): Promise<void> {
    return this.inbox.markAllRead(recipientId, this.clock.now());
  }
}

@Injectable()
export class CountUnreadNotificationsUseCase {
  constructor(private readonly inbox: NotificationInboxRepository) {}

  execute(recipientId: string): Promise<number> {
    return this.inbox.countUnread(recipientId);
  }
}
