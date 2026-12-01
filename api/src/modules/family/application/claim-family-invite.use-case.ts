import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { GoneError, ValidationError } from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import {
  hashInviteToken,
  normalizeInviteToken,
} from "./family-invite-token.js";
import { FamilyInviteRepository } from "./family-invite.repository.js";
import type { MyFamily } from "./family-management.repository.js";
import { membershipEntityId } from "./membership-entity-id.js";

// One answer for unknown, expired, used and revoked tokens, so a caller
// cannot learn which of them a guessed or leaked token is.
export class InviteUnavailableError extends GoneError {
  override readonly code = "INVITE_UNAVAILABLE";

  constructor() {
    super("Invite is invalid or has expired");
  }
}

export type ClaimResult = { family: MyFamily; joined: boolean };

@Injectable()
export class ClaimFamilyInviteUseCase {
  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly transactions: TransactionRunner,
    private readonly clock: Clock,
    private readonly notifications: NotificationPort
  ) {}

  async execute(profileId: string, input: unknown): Promise<ClaimResult> {
    const token =
      typeof input === "string" && input.length <= 64
        ? normalizeInviteToken(input)
        : null;
    if (!token) throw new ValidationError();
    // Lookup is by the SHA-256 of the token through a unique index, so the
    // query time does not depend on how much of a guess matches a real token.
    const tokenHash = hashInviteToken(token);

    return this.transactions.run(
      async (tx) => {
        const invite = await this.invites.lockInviteByHash(tx, tokenHash);
        if (!invite) throw new InviteUnavailableError();
        const { family } = invite;

        // Already a member: answer the same way for a double tap, a replay or a
        // second invite, and leave this invite for someone else.
        const role = await this.invites.lockActiveMemberRole(
          tx,
          family.id,
          profileId
        );
        if (role) return { family: { ...family, role }, joined: false };

        const now = this.clock.now();
        if (invite.usedAt || invite.revokedAt || invite.expiresAt <= now) {
          throw new InviteUnavailableError();
        }
        if (!(await this.invites.joinAsMember(tx, family.id, profileId, now))) {
          // A concurrent claim of another invite for this family won the race.
          const current = await this.invites.lockActiveMemberRole(
            tx,
            family.id,
            profileId
          );
          if (!current) throw new InviteUnavailableError();
          return { family: { ...family, role: current }, joined: false };
        }
        await this.invites.markInviteUsed(tx, invite.id, now);
        // Commits with the join, and the port skips the joiner (#43). The
        // entity is this membership, so the dedup key (recipient, MEMBER_JOINED,
        // membership) is per family: joining another family notifies again,
        // and a rejoin here reaches only members never told about it.
        await this.notifications.notify(
          {
            type: "MEMBER_JOINED",
            familyId: family.id,
            actorId: profileId,
            entityId: membershipEntityId(family.id, profileId),
            parentId: family.id,
            occurredAt: now,
          },
          tx
        );
        return { family: { ...family, role: "MEMBER" }, joined: true };
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
