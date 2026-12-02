import { Injectable } from "@nestjs/common";
import { ConflictError, NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  ChatRepository,
  ConversationRecord,
  MessageRecord,
} from "./chat.repository.js";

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
    // DIRECT access arrives with F17 (W2-B3); until then it stays hidden.
    if (conversation?.type !== "GROUP") throw new NotFoundError("Not found");
    // The group follows active family membership, so revocation applies at once.
    await this.families.getFamilyForActiveMember(
      callerId,
      conversation.familyId
    );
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
    return this.chat.findOrCreateGroup(familyId);
  }
}

export type SendMessageCommand = {
  callerId: string;
  conversationId: string;
  clientMessageId: string;
  body: string;
};

@Injectable()
export class SendMessageUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly access: ConversationAccessPolicy
  ) {}

  async execute(command: SendMessageCommand): Promise<MessageRecord> {
    // Use the stored id from here on: the path id may differ in case
    // (ParseUUIDPipe accepts upper case), and PostgreSQL returns lower case.
    const conversation = await this.access.requireMember(
      command.callerId,
      command.conversationId
    );
    const stored = await this.chat.insertMessageOnce({
      conversationId: conversation.id,
      senderId: command.callerId,
      clientMessageId: command.clientMessageId,
      body: command.body,
    });
    // A retry matches the original; anything else is a client bug.
    if (
      stored.conversationId !== conversation.id ||
      stored.body !== command.body
    ) {
      throw new ClientMessageIdReusedError();
    }
    return stored;
  }
}
