import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import { MembershipRevocationPort } from "../application/membership-revocation.port.js";

/**
 * DB adapter for the revocation port. Runs on the caller's transaction so a
 * membership change and its revocation commit or roll back together.
 * shortcut: location/chat tables are updated here through the port instead of
 * per-module ports; move the statements into Location/Chat repositories when
 * those modules grow tx-aware revocation methods.
 */
@Injectable()
export class PrismaMembershipRevocation extends MembershipRevocationPort {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async revoke(
    context: TransactionContext,
    familyId: string,
    profileId: string,
    at: Date
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.locationShare.updateMany({
      where: {
        family_id: familyId,
        owner_user_id: profileId,
        state: "ACTIVE",
        revoked_at: null,
      },
      data: { state: "STOPPED", revoked_at: at },
    });
    await tx.locationShareRecipient.deleteMany({
      where: { recipient_user_id: profileId, share: { family_id: familyId } },
    });
    await tx.conversationMember.updateMany({
      where: {
        user_id: profileId,
        left_at: null,
        conversation: { family_id: familyId },
      },
      data: { left_at: at },
    });
  }
}
