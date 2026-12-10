import { Injectable } from "@nestjs/common";
import { ValidationError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { ChatRepository, ConversationRecord } from "./chat.repository.js";

/** A DIRECT conversation as its caller sees it: with the other member. */
export type DirectConversationRecord = ConversationRecord & {
  peerUserId: string;
};

/** F17: get-or-create the open DIRECT conversation of two active members. */
@Injectable()
export class OpenDirectConversationUseCase {
  constructor(
    private readonly chat: ChatRepository,
    private readonly families: FamilyAccessPolicy
  ) {}

  async execute(
    callerId: string,
    familyId: string,
    requestedPeerId: string
  ): Promise<DirectConversationRecord> {
    // The DTO accepts any letter case, but profile ids and the client's cache
    // use the lowercase form Postgres returns.
    const peerUserId = requestedPeerId.toLowerCase();
    if (peerUserId === callerId.toLowerCase()) {
      throw new ValidationError("Cannot open a conversation with yourself");
    }
    // An outsider is turned away before taking any lock.
    await this.families.getFamilyForActiveMember(callerId, familyId);
    // The repository locks the Family and both Profiles, then re-checks that
    // both are ACTIVE members (#30), so a concurrent leave or remove cannot
    // slip in. A peer who is not one gets the same NotFoundError as an
    // outsider, so the caller cannot tell an unknown user from another family's.
    const conversation = await this.chat.findOrCreateDirect(
      familyId,
      callerId,
      peerUserId
    );
    return { ...conversation, peerUserId };
  }
}
