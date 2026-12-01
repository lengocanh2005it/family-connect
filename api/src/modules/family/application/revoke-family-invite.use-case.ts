import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ForbiddenError, NotFoundError } from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import { FamilyInviteRepository } from "./family-invite.repository.js";

@Injectable()
export class RevokeFamilyInviteUseCase {
  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly transactions: TransactionRunner,
    private readonly access: FamilyAccessPolicy,
    private readonly clock: Clock
  ) {}

  // Idempotent: a used, expired or already revoked invite still answers 204.
  execute(profileId: string, familyId: string, inviteId: string) {
    return this.transactions.run(
      async (tx) => {
        const role = await this.access.requireAccessible(
          this.invites.lockActiveMemberRole(tx, familyId, profileId)
        );
        if (role !== "OWNER") throw new ForbiddenError("Family Owner required");
        const found = await this.invites.revokeInvite(
          tx,
          familyId,
          inviteId,
          this.clock.now()
        );
        if (!found) throw new NotFoundError("Not found");
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
