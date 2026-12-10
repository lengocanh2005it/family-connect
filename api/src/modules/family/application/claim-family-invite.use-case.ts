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
import { MembershipReactivationPort } from "./membership-reactivation.port.js";
import type { MyFamily } from "./family-management.repository.js";
import {
  AlreadyInFamilyError,
  isActiveFamilyMembershipUniqueError,
} from "./family-membership-conflict.js";

class InviteUnavailableError extends GoneError {
  override readonly code = "INVITE_UNAVAILABLE";
}

const claimConflicts = {
  INVITE_ALREADY_USED: "Family Invite already used",
  ALREADY_FAMILY_MEMBER: "Already a Family Member",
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
    private readonly reactivation: MembershipReactivationPort,
    private readonly transactions: TransactionRunner,
    private readonly clock: Clock
  ) {}

  async execute(profileId: string, token: string) {
    const tokenHash = hashFamilyInviteToken(normalizeFamilyInviteToken(token));
    try {
      return await this.transactions.run<{ joined: boolean; family: MyFamily }>(
        async (tx) => {
          // Global lock order matches Family lifecycle (#30 review): Family row
          // first, then the Profile, then the invite row. Discovering the Family
          // id needs only an unlocked read; locking it before the Profile is
          // what prevents invite-claim and leave/remove/dissolve deadlocks.
          const familyId = await this.invites.findInviteFamilyId(tx, tokenHash);
          if (!familyId) throw new NotFoundError("Not found");
          if (!(await this.invites.lockFamilyForClaim(tx, familyId))) {
            throw new NotFoundError("Not found");
          }
          await this.invites.lockProfile(tx, profileId);
          const invite = await this.invites.lockInviteForClaim(
            tx,
            tokenHash,
            familyId
          );
          if (!invite) throw new NotFoundError("Not found");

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

          const activeFamilyId =
            await this.invites.findActiveMembershipFamilyId(tx, profileId);
          if (activeFamilyId && activeFamilyId !== familyId) {
            throw new AlreadyInFamilyError();
          }

          const joined = await this.invites.insertClaimMembership(
            tx,
            familyId,
            profileId
          );
          const checkedAt = this.clock.now();
          if (invite.expiresAt <= checkedAt) {
            throw new InviteUnavailableError("Family Invite is unavailable");
          }
          if (!joined) {
            throw new InviteClaimConflict("ALREADY_FAMILY_MEMBER");
          }
          await this.reactivation.reactivate(tx, familyId, profileId);

          await this.invites.markInviteUsed(
            tx,
            invite.id,
            profileId,
            checkedAt
          );
          const family = await this.invites.readClaimFamily(tx, familyId);
          return { joined: true, family: { ...family, role: "MEMBER" } };
        },
        { isolationLevel: "ReadCommitted" }
      );
    } catch (error) {
      if (isActiveFamilyMembershipUniqueError(error)) {
        throw new AlreadyInFamilyError();
      }
      throw error;
    }
  }
}
