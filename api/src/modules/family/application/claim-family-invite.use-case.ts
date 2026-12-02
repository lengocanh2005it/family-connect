import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  GoneError,
  NotFoundError,
} from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import {
  hashFamilyInviteToken,
  normalizeFamilyInviteToken,
} from "./family-invite-token.js";
import { FamilyInviteRepository } from "./family-invite.repository.js";
import type { MyFamily } from "./family-management.repository.js";

class InviteUnavailableError extends GoneError {
  override readonly code = "INVITE_UNAVAILABLE";
}

const claimConflicts = {
  INVITE_ALREADY_USED: "Family Invite already used",
  ALREADY_FAMILY_MEMBER: "Already a Family Member",
  FAMILY_MEMBERSHIP_INACTIVE: "Family Membership is inactive",
};

class InviteClaimConflict extends ConflictError {
  constructor(override readonly code: keyof typeof claimConflicts) {
    super(claimConflicts[code]);
  }
}

@Injectable()
export class ClaimFamilyInviteUseCase {
  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly transactions: TransactionRunner,
    private readonly clock: Clock
  ) {}

  execute(profileId: string, token: string) {
    const tokenHash = hashFamilyInviteToken(normalizeFamilyInviteToken(token));
    return this.transactions.run<{ joined: boolean; family: MyFamily }>(
      async (tx) => {
        const invite = await this.invites.lockInviteForClaim(
          tx,
          tokenHash,
          profileId
        );
        if (!invite) throw new NotFoundError("Not found");
        const { familyId } = invite;

        if (invite.usedAt) {
          if (invite.claimedBy !== profileId)
            throw new InviteClaimConflict("INVITE_ALREADY_USED");
          const membership = await this.invites.readClaimMembership(
            tx,
            familyId,
            profileId
          );
          if (membership?.status !== "ACTIVE")
            throw new InviteClaimConflict("INVITE_ALREADY_USED");
          const family = await this.invites.readClaimFamily(tx, familyId);
          return {
            joined: false,
            family: { ...family, role: membership.role },
          };
        }

        if (
          !invite.createdBy ||
          invite.revokedAt ||
          invite.expiresAt <= this.clock.now()
        ) {
          throw new InviteUnavailableError("Family Invite is unavailable");
        }

        const joined = await this.invites.insertClaimMembership(
          tx,
          familyId,
          profileId
        );
        const membership = joined
          ? null
          : await this.invites.readClaimMembership(tx, familyId, profileId);
        const checkedAt = this.clock.now();
        if (invite.expiresAt <= checkedAt) {
          throw new InviteUnavailableError("Family Invite is unavailable");
        }
        if (!joined) {
          throw new InviteClaimConflict(
            membership?.status === "INACTIVE"
              ? "FAMILY_MEMBERSHIP_INACTIVE"
              : "ALREADY_FAMILY_MEMBER"
          );
        }

        await this.invites.markInviteUsed(tx, invite.id, profileId, checkedAt);
        const family = await this.invites.readClaimFamily(tx, familyId);
        return { joined: true, family: { ...family, role: "MEMBER" } };
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
