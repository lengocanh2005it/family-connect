import { Injectable, Logger } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  NotificationPort,
  NotifyCommand,
} from "../../notifications/application/notification.port.js";
import { HintPublisher } from "../../realtime/application/hint-publisher.js";
import {
  decodeMessageCursor,
  encodeMessageCursor,
} from "../domain/message-cursor.js";
import {
  isPlausibleCaptureTime,
  MessageContent,
  sameSnapshot,
  snapshotOf,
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

/**
 * The one place that decides who may use a conversation. A missing
 * conversation and one the caller may not see both throw the same
 * NotFoundError, so outsiders learn nothing.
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
    // applies at once. A DM also needs the caller to be an active conversation member.
    await this.families.getFamilyForActiveMember(
      callerId,
      conversation.familyId
    );
    if (
      conversation.type === "DIRECT" &&
      !(await this.chat.isActiveConversationMember(conversation.id, callerId))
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
    private readonly families: FamilyAccessPolicy
  ) {}

  async execute(
    callerId: string,
    familyId: string
  ): Promise<ConversationRecord> {
    await this.families.getFamilyForActiveMember(callerId, familyId);
    return this.chat.findOrCreateGroup(familyId, callerId);
  }
}

export type SendMessageCommand = {
  callerId: string;
  conversationId: string;
  clientMessageId: string;
  content: MessageContent;
};

/** True when the stored message is what this command would have stored. */
function isRetryOf(message: MessageRecord, content: MessageContent): boolean {
  switch (content.type) {
    case "TEXT":
      return message.type === "TEXT" && message.body === content.body;
    case "LOCATION":
      return (
        message.type === "LOCATION" &&
        message.location !== null &&
        sameSnapshot(message.location, content.location)
      );
    case "PHOTO":
      // PostgreSQL returns the stored UUID in lowercase, while the request may
      // carry an uppercase one, which validation accepts.
      return (
        message.type === "PHOTO" &&
        message.mediaId?.toLowerCase() === content.mediaId.toLowerCase()
      );
    case "HELP":
      return (
        message.type === "HELP" &&
        message.body === content.body &&
        (message.location === null || content.location === null
          ? message.location === content.location
          : sameSnapshot(message.location, content.location))
      );
  }
}

@Injectable()
export class SendMessageUseCase {
  private readonly logger = new Logger(SendMessageUseCase.name);

  constructor(
    private readonly chat: ChatRepository,
    private readonly access: ConversationAccessPolicy,
    private readonly clock: Clock,
    private readonly notifications: NotificationPort,
    private readonly hints: HintPublisher,
    private readonly media: MediaAccess
  ) {}

  async execute(command: SendMessageCommand): Promise<MessageRecord> {
    const { content } = command;
    // Membership first, so an outsider gets the same 404 whatever they send.
    // Use the stored id from here on: the path id may differ in case
    // (ParseUUIDPipe accepts upper case), and PostgreSQL returns lower case.
    const conversation = await this.access.requireMember(
      command.callerId,
      command.conversationId
    );
    // A DM archived by a leave or remove stays closed (#30): the member who
    // stayed keeps its history but opens a new conversation to write again.
    if (
      conversation.type === "DIRECT" &&
      (await this.chat.hasDepartedMember(conversation.id))
    ) {
      throw new NotFoundError("Not found");
    }
    // A photo may reference only media the sender uploaded to this family;
    // someone else's, another family's, and a random id all get the same 404.
    if (
      content.type === "PHOTO" &&
      !(await this.media.isOwnedBy(
        content.mediaId,
        command.callerId,
        conversation.familyId
      ))
    ) {
      throw new NotFoundError("Not found");
    }
    // A help message is for the whole family (F20), so only its group takes one.
    if (content.type === "HELP" && conversation.type !== "GROUP") {
      throw new ValidationError(
        "A HELP message can only be sent to the family group conversation"
      );
    }
    const snapshot = snapshotOf(content);
    if (
      snapshot !== null &&
      !isPlausibleCaptureTime(snapshot.capturedAt, this.clock.now())
    ) {
      throw new ValidationError("capturedAt must not be in the future");
    }
    const { message: stored, created } = await this.chat.insertMessageOnce({
      conversationId: conversation.id,
      senderId: command.callerId,
      clientMessageId: command.clientMessageId,
      content,
    });
    // A retry matches the original; anything else is a client bug. This is
    // also why resending can never change a stored snapshot (T09).
    if (
      stored.conversationId !== conversation.id ||
      !isRetryOf(stored, content)
    ) {
      throw new ClientMessageIdReusedError();
    }
    // Only the call that stored the row announces it, so a retry adds nothing.
    if (created) await this.announce(conversation, stored);
    return stored;
  }

  /**
   * Inbox rows and hints for a message that is already committed. Best effort:
   * the insert has no transaction to join and there is no outbox, so a failure
   * here is logged and the send still succeeds. Chat history stays the source
   * of truth; the app refetches on resume and reconnect.
   */
  private async announce(
    conversation: ConversationRecord,
    message: MessageRecord
  ): Promise<void> {
    const occurredAt = message.createdAt;
    const attempt = async (what: string, action: () => Promise<void>) => {
      try {
        await action();
      } catch (error) {
        this.logger.error(`Message ${message.id}: ${what} failed`, error);
      }
    };
    await attempt("message hint", () =>
      this.hints.publishToConversation({
        type: "message.created",
        familyId: conversation.familyId,
        conversationId: conversation.id,
        messageId: message.id,
        occurredAt,
      })
    );
    await attempt("notification", async () => {
      // The port drops the actor and anyone who is not an active family member.
      const notified = await this.notifications.notify(
        await this.notifyCommandFor(conversation, message)
      );
      await Promise.all(
        notified.map(({ recipientId, notificationId }) =>
          this.hints.publishToProfiles([recipientId], {
            type: "notification.created",
            notificationId,
            occurredAt,
          })
        )
      );
    });
  }

  /** What the inbox is told about a stored message. */
  private async notifyCommandFor(
    conversation: ConversationRecord,
    message: MessageRecord
  ): Promise<NotifyCommand> {
    const event = {
      familyId: conversation.familyId,
      actorId: message.senderId,
      occurredAt: message.createdAt,
    };
    const aboutMessage = { entityId: message.id, parentId: conversation.id };
    if (conversation.type === "DIRECT") {
      return {
        ...event,
        ...aboutMessage,
        type: "DM_RECEIVED",
        recipientIds: (await this.chat.activeMemberIds(conversation.id)).filter(
          (id) => id !== message.senderId
        ),
      };
    }
    // A help message keeps a row of its own for the whole family, so it never
    // disappears into "5 new messages" (F20). HELP is group-only (see execute).
    if (message.type === "HELP") {
      return { ...event, ...aboutMessage, type: "HELP_REQUESTED" };
    }
    return { ...event, type: "GROUP_MESSAGES", entityId: conversation.id };
  }
}

/**
 * The caller opened the conversation: their inbox rows about it become read
 * (F19). A read group row is closed, so the next message starts a new one.
 */
@Injectable()
export class MarkConversationReadUseCase {
  constructor(
    private readonly access: ConversationAccessPolicy,
    private readonly notifications: NotificationPort
  ) {}

  async execute(callerId: string, conversationId: string): Promise<void> {
    // The same check as reading the history; use the stored id (see SendMessage).
    const conversation = await this.access.requireMember(
      callerId,
      conversationId
    );
    await this.notifications.conversationRead(callerId, conversation.id);
  }
}

export type MessagePage = { items: MessageRecord[]; nextCursor: string | null };

@Injectable()
export class ListMessagesUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly access: ConversationAccessPolicy
  ) {}

  async execute(
    callerId: string,
    conversationId: string,
    query: { cursor?: string; limit?: number }
  ): Promise<MessagePage> {
    // Scope the query to the stored id, not the path id (see SendMessage).
    const conversation = await this.access.requireMember(
      callerId,
      conversationId
    );
    const before =
      query.cursor === undefined ? null : decodeMessageCursor(query.cursor);
    if (query.cursor !== undefined && before === null) {
      throw new ValidationError("Invalid cursor");
    }
    const limit = query.limit ?? DEFAULT_PAGE_SIZE;
    // One extra row tells whether an older page exists.
    const rows = await this.chat.listMessages(
      conversation.id,
      before,
      limit + 1
    );
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    return {
      items,
      nextCursor:
        rows.length > limit && last ? encodeMessageCursor(last) : null,
    };
  }
}
