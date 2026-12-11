import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { SyncPosition } from "../../../shared/sync-cursor.js";
import {
  MessageChange,
  MessageChangesRepository,
} from "../application/message-changes.repository.js";
import { messageFields, toMessage } from "./prisma-chat.repository.js";

@Injectable()
export class PrismaMessageChangesRepository extends MessageChangesRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async listChanges(
    conversationId: string,
    after: SyncPosition | null,
    limit: number,
    memberSince: Date
  ): Promise<MessageChange[]> {
    const rows = await this.prisma.message.findMany({
      where: {
        conversation_id: conversationId,
        ...(after
          ? {
              OR: [
                { updated_at: { gt: after.updatedAt } },
                { updated_at: after.updatedAt, id: { gt: after.id } },
              ],
              NOT: {
                deleted_at: { not: null },
                updated_at: { lt: memberSince },
              },
            }
          : { deleted_at: null }),
      },
      orderBy: [{ updated_at: "asc" }, { id: "asc" }],
      take: limit,
      select: { ...messageFields, updated_at: true, deleted_at: true },
    });
    return rows.map((row) => ({
      ...toMessage(row),
      updatedAt: row.updated_at,
      deletedAt: row.deleted_at,
    }));
  }
}
