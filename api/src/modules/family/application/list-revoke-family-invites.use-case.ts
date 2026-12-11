import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
} from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import { FamilyInviteRepository } from "./family-invite.repository.js";

class InviteAlreadyUsedError extends ConflictError {
  override readonly code = "INVITE_ALREADY_USED";

  constructor() {
    super("Family Invite already used");
  }
}

@Injectable()
export class ListFamilyInvitesUseCase {
  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly transactions: TransactionRunner,
    private readonly access: FamilyAccessPolicy,
    private readonly clock: Clock
  ) {}

  execute(profileId: string, familyId: string) {
    return this.transactions.run(
      async (tx) => {
        const role = await this.access.requireAccessible(
          this.invites.lockActiveMemberRole(tx, familyId, profileId)
        );
        if (role !== "OWNER") throw new ForbiddenError("Family Owner required");
        return this.invites.listOutstandingInvites(
          tx,
          familyId,
          this.clock.now()
        );
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}

@Injectable()
export class RevokeFamilyInviteUseCase {
  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly transactions: TransactionRunner,
    private readonly access: FamilyAccessPolicy,
    private readonly clock: Clock
  ) {}

  execute(profileId: string, familyId: string, inviteId: string) {
    return this.transactions.run(
      async (tx) => {
        // Same lock order as claim (Family, Profile, invite row FOR UPDATE),
        // so claim and revoke serialize on the invite row.
        const role = await this.access.requireAccessible(
          this.invites.lockActiveMemberRole(tx, familyId, profileId)
        );
        if (role !== "OWNER") throw new ForbiddenError("Family Owner required");

        const invite = await this.invites.lockInviteById(
          tx,
          inviteId,
          familyId
        );
        if (!invite) throw new NotFoundError("Not found");
        if (invite.usedAt) throw new InviteAlreadyUsedError();

        const revokedAt = invite.revokedAt ?? this.clock.now();
        if (!invite.revokedAt) {
          await this.invites.markInviteRevoked(tx, invite.id, revokedAt);
        }
        return {
          id: invite.id,
          createdAt: invite.createdAt,
          expiresAt: invite.expiresAt,
          revokedAt,
        };
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
