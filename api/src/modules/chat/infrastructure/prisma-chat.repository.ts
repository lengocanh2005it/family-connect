import { randomUUID } from "node:crypto";
import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { NotFoundError } from "../../../shared/domain-error.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  directPairKey,
  freshDirectPairKey,
} from "../domain/direct-pair-key.js";
import {
  ChatRepository,
  ConversationRecord,
  MessagePosition,
  MessageRecord,
  NewMessage,
  StoredMessage,
} from "../application/chat.repository.js";
import {
  snapshotOf,
  type LocationSnapshot,
  type MessageType,
} from "../domain/message-content.js";

const conversationFields = {
  id: true,
  family_id: true,
  type: true,
  created_at: true,
} as const;

export const messageFields = {
  id: true,
  conversation_id: true,
  sender_id: true,
  client_message_id: true,
  type: true,
  body: true,
  media_id: true,
  location_snapshot: true,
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
  type: string;
  body: string | null;
  media_id: string | null;
  location_snapshot: unknown;
  created_at: Date;
};

const toConversation = (row: ConversationRow): ConversationRecord => ({
  id: row.id,
  familyId: row.family_id,
  type: row.type,
  createdAt: row.created_at,
});

/** `messages.location_snapshot` as JSON: the capture time as an ISO string. */
type StoredSnapshot = Omit<LocationSnapshot, "capturedAt"> & {
  capturedAt: string;
};

const toStoredSnapshot = (snapshot: LocationSnapshot): StoredSnapshot => ({
  lat: snapshot.lat,
  lon: snapshot.lon,
  accuracy: snapshot.accuracy,
  capturedAt: snapshot.capturedAt.toISOString(),
});

const fromStoredSnapshot = (stored: StoredSnapshot): LocationSnapshot => ({
  lat: stored.lat,
  lon: stored.lon,
  accuracy: stored.accuracy,
  capturedAt: new Date(stored.capturedAt),
});

export const toMessage = (row: MessageRow): MessageRecord => ({
  id: row.id,
  conversationId: row.conversation_id,
  senderId: row.sender_id,
  clientMessageId: row.client_message_id,
  type: row.type as MessageType,
  body: row.body,
  mediaId: row.media_id,
  location: row.location_snapshot
    ? fromStoredSnapshot(row.location_snapshot as StoredSnapshot)
    : null,
  createdAt: row.created_at,
});

@Injectable()
export class PrismaChatRepository extends ChatRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async findOrCreateGroup(
    familyId: string,
    profileId: string
  ): Promise<ConversationRecord> {
    // Serialize with leave/remove/rejoin and recheck membership under the locks.
    return this.prisma.$transaction(async (tx) => {
      const [family] = await tx.$queryRaw<{ id: string }[]>`
        SELECT id FROM families WHERE id = ${familyId}::uuid FOR UPDATE
      `;
      if (!family) throw new NotFoundError("Not found");
      await tx.$queryRaw`
        SELECT id FROM profiles WHERE id = ${profileId}::uuid FOR UPDATE
      `;
      const membership = await tx.familyMember.findUnique({
        where: {
          family_id_user_id: { family_id: familyId, user_id: profileId },
        },
        select: { status: true },
      });
      if (membership?.status !== "ACTIVE") {
        throw new NotFoundError("Not found");
      }

      await tx.conversation.createMany({
        data: { family_id: familyId, type: "GROUP", group_family_id: familyId },
        skipDuplicates: true,
      });
      const conversation = await tx.conversation.findUniqueOrThrow({
        where: { group_family_id: familyId },
        select: conversationFields,
      });
      await tx.conversationMember.upsert({
        where: {
          conversation_id_user_id: {
            conversation_id: conversation.id,
            user_id: profileId,
          },
        },
        create: { conversation_id: conversation.id, user_id: profileId },
        update: { left_at: null },
      });
      return toConversation(conversation);
    });
  }

  async findOrCreateDirect(
    familyId: string,
    userA: string,
    userB: string
  ): Promise<ConversationRecord> {
    const baseKey = directPairKey(userA, userB);
    const pairFilter = {
      OR: [
        { direct_pair_key: baseKey },
        { direct_pair_key: { startsWith: `${baseKey}:` } },
      ],
    };
    const a = userA.toLowerCase();
    const b = userB.toLowerCase();
    // Serialized with Family lifecycle (#30 review): lock the Family row
    // first, then both Profiles in UUID order, so concurrent first calls
    // (and concurrent calls after archival) converge on one thread instead
    // of racing the pair-key unique constraint or creating two fresh ones.
    return this.prisma.$transaction(async (tx) => {
      await tx.$queryRaw`
        SELECT id FROM families WHERE id = ${familyId}::uuid FOR UPDATE
      `;
      for (const userId of [a, b].sort()) {
        await tx.$queryRaw`
          SELECT id FROM profiles WHERE id = ${userId}::uuid FOR UPDATE
        `;
      }
      // Authorization (#30 review): both Profiles must be ACTIVE members of
      // this Family, checked under the locks above so a concurrent
      // leave/remove cannot interleave. The protected not-found leaks no
      // membership state to outsiders.
      const activeMembers = await tx.familyMember.findMany({
        where: {
          family_id: familyId,
          user_id: { in: [a, b] },
          status: "ACTIVE",
        },
        select: { user_id: true },
      });
      if (activeMembers.length !== 2) {
        throw new NotFoundError("Not found");
      }
      const candidates = await tx.conversation.findMany({
        where: { family_id: familyId, type: "DIRECT", ...pairFilter },
        select: {
          ...conversationFields,
          members: { select: { user_id: true, left_at: true } },
        },
        orderBy: { created_at: "desc" },
      });
      const open = candidates.find((c) =>
        [a, b].every((u) =>
          c.members.some((m) => m.user_id === u && m.left_at === null)
        )
      );
      if (open) return toConversation(open);

      const key =
        candidates.length > 0
          ? freshDirectPairKey(userA, userB, randomUUID())
          : baseKey;
      const created = await tx.conversation.create({
        data: {
          family_id: familyId,
          type: "DIRECT",
          direct_pair_key: key,
          members: {
            create: [{ user_id: a }, { user_id: b }],
          },
        },
        select: conversationFields,
      });
      return toConversation(created);
    });
  }

  async markLeftForFamily(
    context: TransactionContext,
    familyId: string,
    userId: string,
    leftAt: Date
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.conversationMember.updateMany({
      where: {
        user_id: userId,
        left_at: null,
        conversation: { family_id: familyId },
      },
      data: { left_at: leftAt },
    });
    const group = await tx.conversation.findUnique({
      where: { group_family_id: familyId },
      select: { id: true },
    });
    if (group) {
      await tx.conversationMember.upsert({
        where: {
          conversation_id_user_id: {
            conversation_id: group.id,
            user_id: userId,
          },
        },
        create: {
          conversation_id: group.id,
          user_id: userId,
          left_at: leftAt,
        },
        update: { left_at: leftAt },
      });
    }
  }

  async restoreGroupMembership(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    const group = await tx.conversation.findUnique({
      where: { group_family_id: familyId },
      select: { id: true },
    });
    if (!group) return;
    await tx.conversationMember.upsert({
      where: {
        conversation_id_user_id: {
          conversation_id: group.id,
          user_id: profileId,
        },
      },
      create: { conversation_id: group.id, user_id: profileId },
      update: { left_at: null },
    });
  }

  async findConversation(id: string): Promise<ConversationRecord | null> {
    const row = await this.prisma.conversation.findUnique({
      where: { id },
      select: conversationFields,
    });
    return row && toConversation(row);
  }

  async isActiveConversationMember(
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

  async hasDepartedMember(conversationId: string): Promise<boolean> {
    const departed = await this.prisma.conversationMember.count({
      where: { conversation_id: conversationId, left_at: { not: null } },
    });
    return departed > 0;
  }

  async activeMemberIds(conversationId: string): Promise<string[]> {
    const members = await this.prisma.conversationMember.findMany({
      where: { conversation_id: conversationId, left_at: null },
      select: { user_id: true },
    });
    return members.map((member) => member.user_id);
  }

  async listConversationsWithMedia(
    mediaId: string
  ): Promise<ConversationRecord[]> {
    const rows = await this.prisma.conversation.findMany({
      where: { messages: { some: { media_id: mediaId } } },
      select: conversationFields,
    });
    return rows.map(toConversation);
  }

  async insertMessageOnce(message: NewMessage): Promise<StoredMessage> {
    const { content } = message;
    const snapshot = snapshotOf(content);
    // Same pattern as the group: UNIQUE(sender_id, client_message_id) decides,
    // so a stored message, and its snapshot, is never overwritten (T09).
    const { count } = await this.prisma.message.createMany({
      data: {
        conversation_id: message.conversationId,
        sender_id: message.senderId,
        client_message_id: message.clientMessageId,
        type: content.type,
        body:
          content.type === "LOCATION" || content.type === "PHOTO"
            ? null
            : content.body,
        media_id: content.type === "PHOTO" ? content.mediaId : null,
        ...(snapshot && { location_snapshot: toStoredSnapshot(snapshot) }),
      },
      skipDuplicates: true,
    });
    const row = await this.prisma.message.findUniqueOrThrow({
      where: {
        sender_id_client_message_id: {
          sender_id: message.senderId,
          client_message_id: message.clientMessageId,
        },
      },
      select: messageFields,
    });
    return { message: toMessage(row), created: count === 1 };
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
