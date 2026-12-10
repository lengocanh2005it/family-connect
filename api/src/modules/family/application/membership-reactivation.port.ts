import type { TransactionContext } from "../../../shared/transaction-runner.js";

/** Cross-module effect for restoring the Family GROUP participant on rejoin. */
export abstract class MembershipReactivationPort {
  abstract reactivate(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void>;
}
