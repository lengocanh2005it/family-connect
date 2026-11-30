import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  MembershipRevocationStep,
  type RevokedMembership,
} from "../../family/application/membership-revocation.js";

/**
 * Revocation in the chat module (W2-N5, T10): the user leaves every
 * conversation of the Family (`left_at`). Group chat access already follows
 * active membership; this closes their DIRECT conversations too.
 */
@Injectable()
export class ChatMembershipRevocation extends MembershipRevocationStep {
  async revoke(
    context: TransactionContext,
    { familyId, profileId, revokedAt }: RevokedMembership
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.conversationMember.updateMany({
      where: {
        user_id: profileId,
        left_at: null,
        conversation: { family_id: familyId },
      },
      data: { left_at: revokedAt },
    });
  }
}
