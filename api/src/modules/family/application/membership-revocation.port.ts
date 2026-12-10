import type { TransactionContext } from "../../../shared/transaction-runner.js";

/**
 * Cross-module revocation applied inside the Family lifecycle transaction:
 * stops the Profile's ACTIVE ShareSessions in the Family, removes the Profile
 * from every selected-recipient list in the Family, and stamps left_at on the
 * Profile's conversation memberships in the Family.
 */
export abstract class MembershipRevocationPort {
  abstract revoke(
    tx: TransactionContext,
    familyId: string,
    profileId: string,
    at: Date
  ): Promise<void>;
}
