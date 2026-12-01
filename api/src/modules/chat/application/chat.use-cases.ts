import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import {
  TransactionRunner,
  type TransactionContext,
} from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { ListMyFamiliesUseCase } from "../../family/application/family-management.use-cases.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import {
  ConversationRooms,
  HintPublisher,
} from "../../realtime/application/hint-publisher.js";
import {
  decodeMessageCursor,
  encodeMessageCursor,
} from "../domain/message-cursor.js";
import {
  isPlausibleCaptureTime,
  MessageContent,
  sameSnapshot,
} from "../domain/message-content.js";
import {
  ChatRepository,
  ConversationRecord,
  MessageRecord,
} from "./chat.repository.js";
import { MediaAccess } from "./media-access.port.js";

export const DEFAULT_PAGE_SIZE = 30;

export class ClientMessageIdReusedError extends ConflictError {
  readonly code = "CLIENT_MESSAGE_ID_REUSED";

  constructor() {
    super("clientMessageId was already used for a different message");
  }
}

/** True when the stored message is what this command would have stored. */
function matches(message: MessageRecord, content: MessageContent): boolean {
  if (message.type !== content.type) return false;
  switch (content.type) {
    case "TEXT":
      return message.body === content.body;
    case "LOCATION":
      return (
        message.location !== null &&
        sameSnapshot(message.location, content.location)
      );
    case "PHOTO":
      return false;
  }
}

/**
 * The one place that decides who may use a conversation. A missing
 * conversation and one the caller may not see both throw the same
 * NotFoundError, so outsiders learn nothing.
 *
 * Callers use the returned conversation's id from here on, never the path id:
 * ParseUUIDPipe accepts upper case, PostgreSQL returns lower case, and a
 * string comparison, room name or cursor stream would see two ids.
 */
@Injectable()
export class ConversationAccessPolicy {
  constructor(
    private readonly chat: ChatRepository,
    private readonly families: FamilyAccessPolicy
  ) {}

  async requireMember(
    callerId: string,
    conversationId: string
  ): Promise<ConversationRecord> {
    const conversation = await this.chat.findConversation(conversationId);
    if (conversation === null) throw new NotFoundError("Not found");
    // Every conversation follows active family membership, so revocation
    // applies at once. A DM also needs the caller to be a participant.
    await this.families.getFamilyForActiveMember(
      callerId,
      conversation.familyId
    );
    if (
      conversation.type === "DIRECT" &&
      !(await this.chat.isActiveParticipant(conversation.id, callerId))
    ) {
      throw new NotFoundError("Not found");
    }
    return conversation;
  }
}

@Injectable()
export class GetGroupConversationUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly families: FamilyAccessPolicy,
    private readonly rooms: ConversationRooms
  ) {}

  async execute(
    callerId: string,
    familyId: string
  ): Promise<ConversationRecord> {
    // The stored family id, not the path id (rooms are keyed by string).
    const family = await this.families.getFamilyForActiveMember(
      callerId,
      familyId
    );
    const group = await this.chat.findOrCreateGroup(family.id);
    // Members connected before the group existed hear it without reconnecting.
    this.rooms.joinConversation(group.id, family.id);
    return group;
  }
}

/** The conversation rooms a new socket joins (realtime, #28). */
@Injectable()
export class ListMemberConversationsUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly myFamilies: ListMyFamiliesUseCase
  ) {}

  async execute(
    userId: string
  ): Promise<{ conversationId: string; familyId: string }[]> {
    const families = await this.myFamilies.execute(userId);
    const conversations = await this.chat.listForMember(
      userId,
      families.map(({ id }) => id)
    );
    return conversations.map(({ id, familyId }) => ({
      conversationId: id,
      familyId,
    }));
  }
}

export type SendMessageCommand = {
  callerId: string;
  conversationId: string;
  clientMessageId: string;
  content: MessageContent;
};

@Injectable()
export class SendMessageUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly access: ConversationAccessPolicy,
    private readonly transactions: TransactionRunner,
    private readonly notifications: NotificationPort,
    private readonly hints: HintPublisher,
    private readonly media: MediaAccess,
    private readonly clock: Clock
  ) {}

  async execute(command: SendMessageCommand): Promise<MessageRecord> {
    const conversation = await this.access.requireMember(
      command.callerId,
      command.conversationId
    );
    const { content } = command;
    if (content.type === "PHOTO") {
      await this.media.assertAttachable(
        content.mediaId,
        command.callerId,
        conversation.familyId
      );
      // TODO(#32): store the media reference in attachment_path. Until media
      // storage exists, no PHOTO message is stored.
      throw new ValidationError("Photo messages are not available yet");
    }
    if (
      content.type === "LOCATION" &&
      !isPlausibleCaptureTime(content.location.capturedAt, this.clock.now())
    ) {
      throw new ValidationError("capturedAt must not be in the future");
    }
    // The notification commits with the message, so a failed write leaves
    // nothing behind and the client's retry notifies as if it were the first.
    const { message, created } = await this.transactions.run(
      async (transaction) => {
        const stored = await this.chat.insertMessageOnce(
          {
            conversationId: conversation.id,
            senderId: command.callerId,
            clientMessageId: command.clientMessageId,
            content,
          },
          transaction
        );
        if (stored.created) {
          await this.notify(conversation, stored.message, transaction);
        }
        return stored;
      }
    );
    // A retry matches the original; anything else is a client bug. This is
    // also why a snapshot can never be changed by resending it.
    if (
      message.conversationId !== conversation.id ||
      !matches(message, content)
    ) {
      throw new ClientMessageIdReusedError();
    }
    // Only after commit, and only once: a replay stored nothing new. The run
    // above has committed, so afterCommit runs it now, and a failing hint is
    // logged instead of failing a send that is already stored.
    if (created) {
      this.transactions.afterCommit(
        undefined,
        () =>
          this.hints.publishToConversation(conversation.id, {
            type: "message.created",
            familyId: conversation.familyId,
            conversationId: conversation.id,
            messageId: message.id,
            occurredAt: message.createdAt,
          }),
        "message.created"
      );
    }
    return message;
  }

  private async notify(
    conversation: ConversationRecord,
    message: MessageRecord,
    transaction: TransactionContext
  ) {
    const common = {
      familyId: conversation.familyId,
      actorId: message.senderId,
      occurredAt: message.createdAt,
    };
    if (conversation.type === "GROUP") {
      await this.notifications.notify(
        { type: "GROUP_MESSAGES", ...common, entityId: conversation.id },
        transaction
      );
      return;
    }
    const participants = await this.chat.listParticipantIds(
      conversation.id,
      transaction
    );
    await this.notifications.notify(
      {
        type: "DM_RECEIVED",
        ...common,
        entityId: message.id,
        parentId: conversation.id,
        recipientIds: participants.filter((id) => id !== message.senderId),
      },
      transaction
    );
  }
}

export type MessagePage = { items: MessageRecord[]; nextCursor: string | null };

@Injectable()
export class ListMessagesUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly access: ConversationAccessPolicy,
    private readonly notifications: NotificationPort
  ) {}

  async execute(
    callerId: string,
    conversationId: string,
    query: { cursor?: string; limit?: number }
  ): Promise<MessagePage> {
    const { id } = await this.access.requireMember(callerId, conversationId);
    // Reading the newest page is opening the chat: its inbox rows become
    // read and the next group message starts a new row.
    if (query.cursor === undefined) {
      await this.notifications.conversationOpened(callerId, id);
    }
    const before =
      query.cursor === undefined ? null : decodeMessageCursor(query.cursor);
    if (query.cursor !== undefined && before === null) {
      throw new ValidationError("Invalid cursor");
    }
    const limit = query.limit ?? DEFAULT_PAGE_SIZE;
    // One extra row tells whether an older page exists.
    const rows = await this.chat.listMessages(id, before, limit + 1);
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    return {
      items,
      nextCursor:
        rows.length > limit && last ? encodeMessageCursor(last) : null,
    };
  }
}
