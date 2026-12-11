import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { SyncPosition } from "../../../shared/sync-cursor.js";
import {
  NotificationChange,
  NotificationChangesRepository,
} from "../application/notification-changes.repository.js";
import {
  type InboxSqlRow,
  toInboxRow,
  visibleTo,
} from "./prisma-notification.repository.js";

type ChangeSqlRow = InboxSqlRow & {
  updated_at: Date;
  deleted_at: Date | null;
  visible: boolean;
};

@Injectable()
export class PrismaNotificationChangesRepository extends NotificationChangesRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async listChanges(
    recipientId: string,
    after: SyncPosition | null,
    limit: number
  ): Promise<NotificationChange[]> {
    // Always scoped to the recipient's own rows. With a cursor, rows the inbox
    // hides are read too: they are the tombstones.
    const visible = visibleTo(recipientId);
    const position = after
      ? Prisma.sql`(n.updated_at, n.id) > (${after.updatedAt}, ${after.id}::uuid)`
      : visible;
    const rows = await this.prisma.$queryRaw<ChangeSqlRow[]>`
      SELECT n.id, n.family_id, n.event_type, n.entity_type, n.entity_id,
        n.parent_id, n.actor_id, a.display_name AS actor_display_name,
        n.count, n.latest_at, n.read_at, n.created_at, n.updated_at,
        n.deleted_at, (${visible}) AS visible
      FROM notifications AS n
      LEFT JOIN profiles AS a ON a.id = n.actor_id
      WHERE n.recipient_id = ${recipientId}::uuid AND ${position}
      ORDER BY n.updated_at ASC, n.id ASC
      LIMIT ${limit}`;
    return rows.map((row) => ({
      ...toInboxRow(row),
      updatedAt: row.updated_at,
      // A hidden row was last touched by whatever hid it.
      deletedAt: row.visible ? null : (row.deleted_at ?? row.updated_at),
    }));
  }
}
