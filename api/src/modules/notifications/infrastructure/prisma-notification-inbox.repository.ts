import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  InboxItem,
  InboxPosition,
  NotificationInboxRepository,
} from "../application/notification-inbox.repository.js";

// Only the recipient's rows, and only while they are an active member of the row's family.
const visibleTo = (recipientId: string) => ({
  recipient_id: recipientId,
  family: {
    family_members: {
      some: { user_id: recipientId, status: "ACTIVE" as const },
    },
  },
});

@Injectable()
export class PrismaNotificationInboxRepository extends NotificationInboxRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async list(
    recipientId: string,
    limit: number,
    after: InboxPosition | null
  ): Promise<InboxItem[]> {
    const rows = await this.prisma.notification.findMany({
      where: {
        ...visibleTo(recipientId),
        ...(after && {
          OR: [
            { latest_at: { lt: after.latestAt } },
            { latest_at: after.latestAt, id: { lt: after.id } },
          ],
        }),
      },
      orderBy: [{ latest_at: "desc" }, { id: "desc" }],
      take: limit,
      include: { actor: { select: { display_name: true } } },
    });
    return rows.map((row) => ({
      id: row.id,
      familyId: row.family_id,
      eventType: row.event_type,
      entityType: row.entity_type,
      entityId: row.entity_id,
      parentId: row.parent_id,
      actorId: row.actor_id,
      actorDisplayName: row.actor?.display_name ?? null,
      count: row.count,
      latestAt: row.latest_at,
      readAt: row.read_at,
      createdAt: row.created_at,
    }));
  }

  async markRead(recipientId: string, id: string, now: Date) {
    const found = await this.prisma.notification.count({
      where: { id, ...visibleTo(recipientId) },
    });
    if (found === 0) return false;
    await this.readWhere(
      this.prisma,
      recipientId,
      now,
      Prisma.sql`AND id = ${id}::uuid`
    );
    return true;
  }

  async markAllRead(recipientId: string, now: Date): Promise<void> {
    await this.readWhere(this.prisma, recipientId, now, Prisma.empty);
  }

  async markConversationRead(
    recipientId: string,
    conversationId: string,
    now: Date,
    transaction?: TransactionContext
  ): Promise<void> {
    const client = transaction
      ? (transaction as unknown as Prisma.TransactionClient)
      : this.prisma;
    await this.readWhere(
      client,
      recipientId,
      now,
      Prisma.sql`AND (entity_id = ${conversationId}::uuid OR parent_id = ${conversationId}::uuid)`
    );
  }

  countUnread(recipientId: string): Promise<number> {
    return this.prisma.notification.count({
      where: { ...visibleTo(recipientId), read_at: null },
    });
  }

  // Reading a GROUP_MESSAGES row releases its dedup key, so the next message opens a new row.
  private readWhere(
    client: Prisma.TransactionClient,
    recipientId: string,
    now: Date,
    condition: Prisma.Sql
  ) {
    return client.$executeRaw`
      UPDATE notifications
      SET read_at = ${now},
          dedup_key = CASE WHEN event_type = 'GROUP_MESSAGES' THEN NULL ELSE dedup_key END
      WHERE recipient_id = ${recipientId}::uuid AND read_at IS NULL ${condition}`;
  }
}
