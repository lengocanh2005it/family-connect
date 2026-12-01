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
    // The stored family id from here on, not the path id: socket rooms are
    // keyed by string, so an upper-case id would reach no one.
    const family = await this.families.getFamilyForActiveMember(
      callerId,
      familyId
    );
    await this.families.getFamilyForActiveMember(peerUserId, family.id);
    const conversation = await this.chat.findOrCreateDirect(
      family.id,
      directPairKey(callerId, peerUserId),
      [callerId, peerUserId]
    );
    // Both participants hear the conversation without reconnecting.
    this.rooms.joinConversation(conversation.id, family.id, [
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
    const family = await this.families.getFamilyForActiveMember(
      callerId,
      familyId
    );
    return this.chat.listDirectForUser(family.id, callerId);
  }
}
