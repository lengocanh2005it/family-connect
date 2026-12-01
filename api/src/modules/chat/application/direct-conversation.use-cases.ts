import { Injectable } from "@nestjs/common";
import { ValidationError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { ConversationRooms } from "../../realtime/application/hint-publisher.js";
import { directPairKey } from "../domain/direct-pair-key.js";
import { ChatRepository, DirectConversationRecord } from "./chat.repository.js";

/** F17: get-or-create the one DIRECT conversation of two active members. */
@Injectable()
export class OpenDirectConversationUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly families: FamilyAccessPolicy,
    private readonly rooms: ConversationRooms
  ) {}

  async execute(
    callerId: string,
    familyId: string,
    requestedPeerId: string
  ): Promise<DirectConversationRecord> {
    // The DTO accepts any letter case, but profile ids, socket rooms and the
    // client's cache use the lowercase form Postgres returns.
    const peerUserId = requestedPeerId.toLowerCase();
    if (peerUserId === callerId.toLowerCase()) {
      throw new ValidationError("Cannot open a conversation with yourself");
    }
    // Both checks throw the same NotFoundError, so the caller cannot tell an
    // unknown user from a member of another family.
    await this.families.getFamilyForActiveMember(callerId, familyId);
    await this.families.getFamilyForActiveMember(peerUserId, familyId);
    const conversation = await this.chat.findOrCreateDirect(
      familyId,
      directPairKey(callerId, peerUserId),
      [callerId, peerUserId]
    );
    // Both participants hear the conversation without reconnecting.
    this.rooms.joinConversation(conversation.id, familyId, [
      callerId,
      peerUserId,
    ]);
    return { ...conversation, peerUserId };
  }
}

@Injectable()
export class ListDirectConversationsUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly families: FamilyAccessPolicy
  ) {}

  async execute(
    callerId: string,
    familyId: string
  ): Promise<DirectConversationRecord[]> {
    await this.families.getFamilyForActiveMember(callerId, familyId);
    return this.chat.listDirectForUser(familyId, callerId);
  }
}
