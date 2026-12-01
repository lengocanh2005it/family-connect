import { Injectable } from "@nestjs/common";
import type { TransactionContext } from "../../../shared/transaction-runner.js";

export type RevokedMembership = {
  familyId: string;
  profileId: string;
  revokedAt: Date;
};

/**
 * Port the family module defines and other modules implement (W2-N5, T10):
 * cut a member off inside the transaction that makes the membership INACTIVE,
 * so their data stops in the same commit. Register an implementation with
 * MembershipRevocationRegistry from the implementing module's composition root.
 */
export abstract class MembershipRevocationStep {
  abstract revoke(
    tx: TransactionContext,
    membership: RevokedMembership
  ): Promise<void>;
}

/** Collects every module's revocation step. Exported by FamilyModule. */
@Injectable()
export class MembershipRevocationRegistry {
  private readonly steps: MembershipRevocationStep[] = [];

  register(step: MembershipRevocationStep): void {
    this.steps.push(step);
  }

  async revoke(
    tx: TransactionContext,
    membership: RevokedMembership
  ): Promise<void> {
    for (const step of this.steps) await step.revoke(tx, membership);
  }
}
