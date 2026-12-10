import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";

export type FamilySummary = { id: string; name: string };

export abstract class FamilyRepository {
  abstract findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null>;

  /**
   * Locks the Family row FOR UPDATE inside tx (#30 global lock order:
   * Family first, then Profiles). Returns false when the Family is missing.
   */
  abstract lockFamily(
    tx: TransactionContext,
    familyId: string
  ): Promise<boolean>;

  /** Locks a Profile row FOR UPDATE inside a transaction. */
  abstract lockProfile(
    tx: TransactionContext,
    profileId: string
  ): Promise<void>;

  /**
   * Role of the Profile's ACTIVE membership in the Family, read inside tx.
   * Callers must already hold the Family lock so the view stays serialized
   * against lifecycle revocation. Null when not an active member.
   */
  abstract findActiveMembershipRole(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<FamilyRole | null>;
}
