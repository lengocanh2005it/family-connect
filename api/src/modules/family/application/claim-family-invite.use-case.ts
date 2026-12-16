import { Injectable, Logger } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ConflictError, NotFoundError } from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import {
  NotificationPort,
  type NotifiedRecipient,
} from "../../notifications/application/notification.port.js";
import { HintPublisher } from "../../realtime/application/hint-publisher.js";
import { InviteUnavailableError } from "./family-invite-errors.js";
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
  private readonly logger = new Logger(ClaimFamilyInviteUseCase.name);

  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly reactivation: MembershipReactivationPort,
    private readonly transactions: TransactionRunner,
    private readonly clock: Clock,
    private readonly notifications: NotificationPort,
    private readonly hints: HintPublisher
  ) {}

  async execute(profileId: string, token: string) {
    const tokenHash = hashFamilyInviteToken(normalizeFamilyInviteToken(token));
    const { result, notified, occurredAt } = await this.claim(
      profileId,
      tokenHash
    );
    await this.publishHints(notified, occurredAt);
    return result;
  }

  /** After commit: hints are best effort and never fail a join that succeeded. */
  private async publishHints(
    notified: NotifiedRecipient[],
    occurredAt: Date
  ): Promise<void> {
    try {
      await Promise.all(
        notified.map(({ recipientId, notificationId }) =>
          this.hints.publishToProfiles([recipientId], {
            type: "notification.created",
            notificationId,
            occurredAt,
          })
        )
      );
    } catch (error) {
      this.logger.error("Notification hint failed", error);
    }
  }

  private async claim(profileId: string, tokenHash: string) {
    try {
      return await this.transactions.run<{
        result: { joined: boolean; family: MyFamily };
        notified: NotifiedRecipient[];
        occurredAt: Date;
      }>(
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
              result: {
                joined: false,
                family: { ...family, role: membership.role },
              },
              notified: [],
              occurredAt: this.clock.now(),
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
          const notified = await this.notifications.notify(
            {
              type: "MEMBER_JOINED",
              familyId,
              actorId: profileId,
              entityId: profileId,
              // A rejoin is a new membership, so it is announced again.
              dedupKeySuffix: invite.id,
              occurredAt: checkedAt,
            },
            tx
          );
          return {
            result: { joined: true, family: { ...family, role: "MEMBER" } },
            notified,
            occurredAt: checkedAt,
          };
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
