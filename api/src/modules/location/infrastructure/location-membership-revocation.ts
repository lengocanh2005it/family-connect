import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  MembershipRevocationStep,
  type RevokedMembership,
} from "../../family/application/membership-revocation.js";

/**
 * Revocation in the location module (W2-N5, T10, SEC-09): stops the user's
 * active shares in the Family, so they can no longer upload samples or be
 * seen live, and removes them as a recipient of everyone else's shares there.
 */
@Injectable()
export class LocationMembershipRevocation extends MembershipRevocationStep {
  async revoke(
    context: TransactionContext,
    { familyId, profileId, revokedAt }: RevokedMembership
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.locationShare.updateMany({
      where: { family_id: familyId, owner_user_id: profileId, state: "ACTIVE" },
      data: { state: "STOPPED", revoked_at: revokedAt },
    });
    await tx.locationShareRecipient.deleteMany({
      where: { recipient_user_id: profileId, share: { family_id: familyId } },
    });
  }
}
