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

class InviteClaimConflict extends ConflictError {
  constructor(
    override readonly code:
      | "INVITE_ALREADY_USED"
      | "ALREADY_FAMILY_MEMBER"
      | "FAMILY_MEMBERSHIP_INACTIVE",
    message: string
  ) {
    super(message);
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
        const { family } = invite;

        if (invite.usedAt) {
          if (invite.claimedBy === profileId) {
            const membership = await this.invites.readClaimMembership(
              tx,
              family.id,
              profileId
            );
            if (membership?.status === "ACTIVE") {
              return {
                joined: false,
                family: { ...family, role: membership.role },
              };
            }
          }
          throw new InviteClaimConflict(
            "INVITE_ALREADY_USED",
            "Family Invite already used"
          );
        }

        if (
          !invite.createdBy ||
          invite.revokedAt ||
          invite.expiresAt <= this.clock.now()
        ) {
          throw new InviteUnavailableError("Family Invite is unavailable");
        }

        if (
          !(await this.invites.insertClaimMembership(tx, family.id, profileId))
        ) {
          const membership = await this.invites.readClaimMembership(
            tx,
            family.id,
            profileId
          );
          if (membership?.status === "INACTIVE") {
            throw new InviteClaimConflict(
              "FAMILY_MEMBERSHIP_INACTIVE",
              "Family Membership is inactive"
            );
          }
          throw new InviteClaimConflict(
            "ALREADY_FAMILY_MEMBER",
            "Already a Family Member"
          );
        }

        const usedAt = this.clock.now();
        if (invite.expiresAt <= usedAt) {
          throw new InviteUnavailableError("Family Invite is unavailable");
        }
        await this.invites.markInviteUsed(tx, invite.id, profileId, usedAt);
        return { joined: true, family: { ...family, role: "MEMBER" } };
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
