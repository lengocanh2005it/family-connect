import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { NotifiedRecipient } from "../application/notification.port.js";
import {
  InboxPosition,
  InboxRow,
  NotificationRepository,
  NotificationWrite,
} from "../application/notification.repository.js";

/**
 * Rows the recipient may see in their inbox (alias `n`): their own, from a
 * family they are still an active member of, whose target still exists.
 *
 * A deleted target is skipped here, at read time, instead of relying only on
 * owners calling `entityDeleted`: moments, comments and messages are soft
 * deleted, and a missed call would leave a row pointing at nothing. Reading
 * the target tables is a read-only existence check (like `record` reading
 * family_members); no other module's code is imported. CHECKIN has no table
 * yet, so the check-in module must call `entityDeleted` when one is deleted.
 *
 * A message in a conversation the recipient has left (`left_at`) is skipped
 * too: leaving archives their DMs and a rejoin does not reopen them, so chat
 * answers 404 for that thread.
 */
export const visibleTo = (recipientId: string) => Prisma.sql`
  n.recipient_id = ${recipientId}::uuid
  AND n.deleted_at IS NULL
  AND EXISTS (
    SELECT 1 FROM family_members AS fm
    WHERE fm.family_id = n.family_id AND fm.user_id = n.recipient_id
      AND fm.status = 'ACTIVE')
  AND CASE n.entity_type
    WHEN 'COMMENT' THEN EXISTS (
      SELECT 1 FROM moment_comments AS c JOIN moments AS mo ON mo.id = c.moment_id
      WHERE c.id = n.entity_id AND c.deleted_at IS NULL AND mo.deleted_at IS NULL)
    WHEN 'MESSAGE' THEN EXISTS (
      SELECT 1 FROM messages AS msg
      WHERE msg.id = n.entity_id AND msg.deleted_at IS NULL
        AND NOT EXISTS (
          SELECT 1 FROM conversation_members AS cm
          WHERE cm.conversation_id = msg.conversation_id
            AND cm.user_id = n.recipient_id AND cm.left_at IS NOT NULL))
    WHEN 'CONVERSATION' THEN EXISTS (
      SELECT 1 FROM conversations AS cv WHERE cv.id = n.entity_id)
    WHEN 'PROFILE' THEN EXISTS (
      SELECT 1 FROM profiles AS p WHERE p.id = n.entity_id)
    ELSE TRUE
  END`;

export type InboxSqlRow = {
  id: string;
  family_id: string;
  event_type: InboxRow["eventType"];
  entity_type: InboxRow["entityType"];
  entity_id: string;
  parent_id: string | null;
  actor_id: string | null;
  actor_display_name: string | null;
  count: number;
  latest_at: Date;
  read_at: Date | null;
  created_at: Date;
};

export const toInboxRow = (r: InboxSqlRow): InboxRow => ({
  id: r.id,
  familyId: r.family_id,
  eventType: r.event_type,
  entityType: r.entity_type,
  entityId: r.entity_id,
  parentId: r.parent_id,
  actorId: r.actor_id,
  actorDisplayName: r.actor_display_name,
  count: r.count,
  latestAt: r.latest_at,
  readAt: r.read_at,
  createdAt: r.created_at,
});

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
  ): Promise<NotifiedRecipient[]> {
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
    // RETURNING skips rows that DO NOTHING left alone.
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
    return rows.map((row) => ({
      recipientId: row.recipient_id,
      notificationId: row.id,
    }));
  }

  async deleteForEntity(
    entityId: string,
    transaction?: TransactionContext
  ): Promise<void> {
    const client = this.client(transaction);
    const target = Prisma.sql`(n.entity_id = ${entityId}::uuid OR n.parent_id = ${entityId}::uuid)`;
    const activeRecipient = Prisma.sql`EXISTS (
      SELECT 1 FROM family_members AS fm
      WHERE fm.family_id = n.family_id AND fm.user_id = n.recipient_id
        AND fm.status = 'ACTIVE')`;
    // A recipient who left the family already has the tombstone and must not
    // hear about later deletions there: their rows are removed for good, so a
    // rejoin cannot bring them back either.
    await client.$executeRaw`
      DELETE FROM notifications AS n
      WHERE ${target} AND NOT ${activeRecipient}`;
    // For active recipients a soft delete, so sync can send the rows as
    // tombstones. The dedup key is released like on a read: a deleted row
    // never blocks a new one.
    await client.$executeRaw`
      UPDATE notifications AS n SET deleted_at = now(), dedup_key = NULL
      WHERE ${target} AND n.deleted_at IS NULL`;
  }

  async list(
    recipientId: string,
    limit: number,
    after: InboxPosition | null
  ): Promise<InboxRow[]> {
    // The cursor carries milliseconds; every latest_at is written from a JS
    // Date (never SQL now()), so no row has sub-millisecond time to skip.
    const keyset = after
      ? Prisma.sql`AND (n.latest_at, n.id) < (${after.latestAt}, ${after.id}::uuid)`
      : Prisma.empty;
    const rows = await this.prisma.$queryRaw<InboxSqlRow[]>`
      SELECT n.id, n.family_id, n.event_type, n.entity_type, n.entity_id,
        n.parent_id, n.actor_id, a.display_name AS actor_display_name,
        n.count, n.latest_at, n.read_at, n.created_at
      FROM notifications AS n
      LEFT JOIN profiles AS a ON a.id = n.actor_id
      WHERE ${visibleTo(recipientId)} ${keyset}
      ORDER BY n.latest_at DESC, n.id DESC
      LIMIT ${limit}`;
    return rows.map(toInboxRow);
  }

  async countUnread(recipientId: string): Promise<number> {
    const [{ count }] = await this.prisma.$queryRaw<[{ count: number }]>`
      SELECT count(*)::int AS count FROM notifications AS n
      WHERE n.read_at IS NULL AND ${visibleTo(recipientId)}`;
    return count;
  }

  async markRead(recipientId: string, id: string, now: Date) {
    // Visible rows only, so the 404 matches what GET /notifications lists.
    const [found] = await this.prisma.$queryRaw<{ id: string }[]>`
      SELECT n.id FROM notifications AS n
      WHERE n.id = ${id}::uuid AND ${visibleTo(recipientId)}`;
    if (!found) return false;
    await this.read(
      this.prisma,
      recipientId,
      now,
      Prisma.sql`AND id = ${id}::uuid`
    );
    return true;
  }

  async markAllRead(recipientId: string, now: Date): Promise<void> {
    await this.read(this.prisma, recipientId, now, Prisma.empty);
  }

  async markConversationRead(
    recipientId: string,
    conversationId: string,
    now: Date,
    transaction?: TransactionContext
  ): Promise<void> {
    await this.read(
      this.client(transaction),
      recipientId,
      now,
      Prisma.sql`AND (entity_id = ${conversationId}::uuid OR parent_id = ${conversationId}::uuid)`
    );
  }

  // Reading a GROUP_MESSAGES row releases its dedup key, so the next message
  // opens a new row instead of collapsing into a read one.
  private read(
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
