import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  NotificationRepository,
  NotificationWrite,
  RecordedNotification,
} from "../application/notification.repository.js";

@Injectable()
export class PrismaNotificationRepository extends NotificationRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  private client(transaction?: TransactionContext) {
    return transaction
      ? (transaction as unknown as Prisma.TransactionClient)
      : this.prisma;
  }

  async record(
    write: NotificationWrite,
    transaction?: TransactionContext
  ): Promise<RecordedNotification[]> {
    const recipientFilter = write.recipientIds
      ? Prisma.sql`AND m.user_id = ANY(${[...write.recipientIds]}::uuid[])`
      : Prisma.empty;
    // One statement for all recipients: the unique (recipient_id, dedup_key) index
    // decides between insert, no-op (dedup) and in-place update (collapse).
    // On collapse, an older event arriving late must not take over the actor.
    const onConflict = write.collapse
      ? Prisma.sql`DO UPDATE SET
          count = notifications.count + 1,
          actor_id = CASE
            WHEN EXCLUDED.latest_at >= notifications.latest_at
            THEN EXCLUDED.actor_id
            ELSE notifications.actor_id
          END,
          latest_at = GREATEST(notifications.latest_at, EXCLUDED.latest_at)`
      : Prisma.sql`DO NOTHING`;
    const rows = await this.client(transaction).$queryRaw<
      { id: string; recipient_id: string }[]
    >`
      INSERT INTO notifications
        (id, recipient_id, family_id, event_type, entity_type, entity_id,
         parent_id, actor_id, latest_at, dedup_key)
      SELECT gen_random_uuid(), m.user_id, m.family_id,
        ${write.eventType}::"NotificationEventType",
        ${write.entityType}::"NotificationEntityType",
        ${write.entityId}::uuid, ${write.parentId}::uuid, ${write.actorId}::uuid,
        ${write.latestAt}, ${write.dedupKey}
      FROM family_members AS m
      WHERE m.family_id = ${write.familyId}::uuid
        AND m.status = 'ACTIVE'
        AND m.user_id <> ${write.actorId}::uuid
        ${recipientFilter}
      ON CONFLICT (recipient_id, dedup_key) ${onConflict}
      RETURNING id, recipient_id`;
    return rows.map((row) => ({ id: row.id, recipientId: row.recipient_id }));
  }

  async deleteForEntity(
    entityId: string,
    transaction?: TransactionContext
  ): Promise<void> {
    // Soft delete, so sync can send a tombstone. Releasing the dedup key
    // keeps a deleted row from absorbing or blocking a later event.
    await this.client(transaction).notification.updateMany({
      where: {
        OR: [{ entity_id: entityId }, { parent_id: entityId }],
        deleted_at: null,
      },
      data: { deleted_at: new Date(), dedup_key: null },
    });
  }
}
