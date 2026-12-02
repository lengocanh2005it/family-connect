import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import {
  ChatRepository,
  ConversationRecord,
  MessagePosition,
  MessageRecord,
  NewTextMessage,
} from "../application/chat.repository.js";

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
  body: true,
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
  body: string | null;
  created_at: Date;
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
  type: "TEXT",
  body: row.body,
  createdAt: row.created_at,
});

@Injectable()
export class PrismaChatRepository extends ChatRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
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

  async insertMessageOnce(message: NewTextMessage): Promise<MessageRecord> {
    // Same pattern as the group: UNIQUE(sender_id, client_message_id) decides.
    await this.prisma.message.createMany({
      data: {
        conversation_id: message.conversationId,
        sender_id: message.senderId,
        client_message_id: message.clientMessageId,
        type: "TEXT",
        body: message.body,
      },
      skipDuplicates: true,
    });
    return toMessage(
      await this.prisma.message.findUniqueOrThrow({
        where: {
          sender_id_client_message_id: {
            sender_id: message.senderId,
            client_message_id: message.clientMessageId,
          },
        },
        select: messageFields,
      })
    );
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
}
