import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { SyncPosition } from "../../../shared/sync-cursor.js";
import {
  ChatRepository,
  ConversationRecord,
  DirectConversationRecord,
  MessagePosition,
  MessageRecord,
  NewMessage,
  StoredMessage,
} from "../application/chat.repository.js";
import type {
  MessageChange,
  MessageChangesRepository,
} from "../application/message-changes.repository.js";
import type {
  LocationSnapshot,
  MessageType,
} from "../domain/message-content.js";

const conversationFields = {
  id: true,
  family_id: true,
  type: true,
  created_at: true,
} as const;

const messageFields = {
  id: true,
  conversation_id: true,
  sender_id: true,
  client_message_id: true,
  type: true,
  body: true,
  location_snapshot: true,
  attachment_path: true,
  created_at: true,
} as const;

type ConversationRow = {
  id: string;
  family_id: string;
  type: ConversationRecord["type"];
  created_at: Date;
};

type MessageRow = {
  id: string;
  conversation_id: string;
  sender_id: string;
  client_message_id: string;
  type: MessageType;
  body: string | null;
  location_snapshot: Prisma.JsonValue;
  /** For PHOTO: the media id (#32). The file itself stays in media storage. */
  attachment_path: string | null;
  created_at: Date;
};

/** How a snapshot is kept in `messages.location_snapshot`. */
type StoredSnapshot = {
  lat: number;
  lon: number;
  accuracy: number;
  capturedAt: string;
};

const toStoredSnapshot = (snapshot: LocationSnapshot): StoredSnapshot => ({
  lat: snapshot.lat,
  lon: snapshot.lon,
  accuracy: snapshot.accuracy,
  capturedAt: snapshot.capturedAt.toISOString(),
});

const fromStoredSnapshot = (
  value: Prisma.JsonValue
): LocationSnapshot | null => {
  if (value === null) return null;
  const stored = value as StoredSnapshot;
  return {
    lat: stored.lat,
    lon: stored.lon,
    accuracy: stored.accuracy,
    capturedAt: new Date(stored.capturedAt),
  };
};

/** The columns each message type fills. */
const toStoredContent = (content: NewMessage["content"]) => {
  switch (content.type) {
    case "TEXT":
      return { body: content.body };
    case "LOCATION":
      return { location_snapshot: toStoredSnapshot(content.location) };
    case "PHOTO":
      return { attachment_path: content.mediaId };
  }
};

const toConversation = (row: ConversationRow): ConversationRecord => ({
  id: row.id,
  familyId: row.family_id,
  type: row.type,
  createdAt: row.created_at,
});

const toMessage = (row: MessageRow): MessageRecord => ({
  id: row.id,
  conversationId: row.conversation_id,
  senderId: row.sender_id,
  clientMessageId: row.client_message_id,
  type: row.type,
  body: row.body,
  location: fromStoredSnapshot(row.location_snapshot),
  mediaId: row.type === "PHOTO" ? row.attachment_path : null,
  createdAt: row.created_at,
});

@Injectable()
export class PrismaChatRepository
  extends ChatRepository
  implements MessageChangesRepository
{
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  private client(transaction?: TransactionContext) {
    return transaction
      ? (transaction as unknown as Prisma.TransactionClient)
      : this.prisma;
  }

  async findOrCreateGroup(familyId: string): Promise<ConversationRecord> {
    // INSERT ... ON CONFLICT DO NOTHING: a racing insert waits for the winner,
    // then the read below sees the committed row.
    await this.prisma.conversation.createMany({
      data: { family_id: familyId, type: "GROUP", group_family_id: familyId },
      skipDuplicates: true,
    });
    return toConversation(
      await this.prisma.conversation.findUniqueOrThrow({
        where: { group_family_id: familyId },
        select: conversationFields,
      })
    );
  }

  async findConversation(id: string): Promise<ConversationRecord | null> {
    const row = await this.prisma.conversation.findUnique({
      where: { id },
      select: conversationFields,
    });
    return row && toConversation(row);
  }

  async findOrCreateDirect(
    familyId: string,
    pairKey: string,
    userIds: [string, string]
  ): Promise<ConversationRecord> {
    // Same pattern as the group, on UNIQUE(family_id, direct_pair_key).
    await this.prisma.conversation.createMany({
      data: { family_id: familyId, type: "DIRECT", direct_pair_key: pairKey },
      skipDuplicates: true,
    });
    const row = await this.prisma.conversation.findUniqueOrThrow({
      where: {
        family_id_direct_pair_key: {
          family_id: familyId,
          direct_pair_key: pairKey,
        },
      },
      select: conversationFields,
    });
    await this.prisma.conversationMember.createMany({
      data: userIds.map((user_id) => ({ conversation_id: row.id, user_id })),
      skipDuplicates: true,
    });
    // Both users were just verified active, so a past leave no longer applies.
    await this.prisma.conversationMember.updateMany({
      where: {
        conversation_id: row.id,
        user_id: { in: userIds },
        left_at: { not: null },
      },
      data: { left_at: null },
    });
    return toConversation(row);
  }

  async listConversationsWithMedia(mediaId: string): Promise<string[]> {
    const rows = await this.prisma.message.findMany({
      where: { type: "PHOTO", attachment_path: mediaId, deleted_at: null },
      select: { conversation_id: true },
      distinct: ["conversation_id"],
    });
    return rows.map((row) => row.conversation_id);
  }

  async listMediaInMessages(mediaIds: string[]): Promise<string[]> {
    const rows = await this.prisma.message.findMany({
      where: { type: "PHOTO", attachment_path: { in: mediaIds } },
      select: { attachment_path: true },
      distinct: ["attachment_path"],
    });
    return rows.flatMap((row) => row.attachment_path ?? []);
  }

  async isActiveParticipant(
    conversationId: string,
    userId: string
  ): Promise<boolean> {
    const count = await this.prisma.conversationMember.count({
      where: {
        conversation_id: conversationId,
        user_id: userId,
        left_at: null,
      },
    });
    return count === 1;
  }

  async listDirectForUser(
    familyId: string,
    userId: string
  ): Promise<DirectConversationRecord[]> {
    const rows = await this.prisma.conversation.findMany({
      where: {
        family_id: familyId,
        type: "DIRECT",
        members: { some: { user_id: userId, left_at: null } },
      },
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      select: {
        ...conversationFields,
        members: {
          where: { user_id: { not: userId } },
          select: { user_id: true },
        },
      },
    });
    return rows.flatMap(({ members, ...row }) =>
      members.map((peer) => ({
        ...toConversation(row),
        peerUserId: peer.user_id,
      }))
    );
  }

  async listParticipantIds(
    conversationId: string,
    transaction?: TransactionContext
  ): Promise<string[]> {
    const rows = await this.client(transaction).conversationMember.findMany({
      where: { conversation_id: conversationId, left_at: null },
      select: { user_id: true },
    });
    return rows.map(({ user_id }) => user_id);
  }

  async listForMember(
    userId: string,
    familyIds: string[]
  ): Promise<ConversationRecord[]> {
    if (familyIds.length === 0) return [];
    // Group chats have no member rows: access follows family membership.
    const rows = await this.prisma.conversation.findMany({
      where: {
        family_id: { in: familyIds },
        OR: [
          { type: "GROUP" },
          { members: { some: { user_id: userId, left_at: null } } },
        ],
      },
      select: conversationFields,
    });
    return rows.map(toConversation);
  }

  async insertMessageOnce(
    message: NewMessage,
    transaction?: TransactionContext
  ): Promise<StoredMessage> {
    const client = this.client(transaction);
    const { content } = message;
    // Same pattern as the group: UNIQUE(sender_id, client_message_id) decides.
    const { count } = await client.message.createMany({
      data: {
        conversation_id: message.conversationId,
        sender_id: message.senderId,
        client_message_id: message.clientMessageId,
        type: content.type,
        ...toStoredContent(content),
      },
      skipDuplicates: true,
    });
    const stored = await client.message.findUniqueOrThrow({
      where: {
        sender_id_client_message_id: {
          sender_id: message.senderId,
          client_message_id: message.clientMessageId,
        },
      },
      select: messageFields,
    });
    return { message: toMessage(stored), created: count === 1 };
  }

  async listMessages(
    conversationId: string,
    before: MessagePosition | null,
    limit: number
  ): Promise<MessageRecord[]> {
    const rows = await this.prisma.message.findMany({
      where: {
        conversation_id: conversationId,
        deleted_at: null,
        ...(before && {
          OR: [
            { created_at: { lt: before.createdAt } },
            { created_at: before.createdAt, id: { lt: before.id } },
          ],
        }),
      },
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      take: limit,
      select: messageFields,
    });
    return rows.map(toMessage);
  }

  async listMessageChanges(
    conversationId: string,
    after: SyncPosition | null,
    limit: number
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
