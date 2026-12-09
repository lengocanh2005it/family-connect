import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";
import { FamilyRepository, FamilySummary } from "./family.repository.js";

@Injectable()
export class FamilyAccessPolicy {
  constructor(private readonly families: FamilyRepository) {}

  getFamilyForActiveMember(
    profileId: string,
    familyId: string
  ): Promise<FamilySummary> {
    return this.requireAccessible(
      this.families.findForActiveMember(familyId, profileId)
    );
  }

  /**
   * Locks the Family row, then re-checks ACTIVE membership inside tx (#30).
   * Writers elsewhere (lifecycle, invite claim, share creation) take the same
   * Family-first lock, so the membership view cannot change under the caller.
   */
  async requireActiveMemberInTransaction(
    tx: TransactionContext,
    profileId: string,
    familyId: string
  ): Promise<FamilyRole> {
    if (!(await this.families.lockFamily(tx, familyId))) {
      throw new NotFoundError("Not found");
    }
    const role = await this.families.findActiveMembershipRole(
      tx,
      familyId,
      profileId
    );
    if (role === null) throw new NotFoundError("Not found");
    return role;
  }

  // The query must apply the active membership predicate to the returned data.
  async requireAccessible<T>(scopedQuery: Promise<T | null>): Promise<T> {
    const resource = await scopedQuery;
    if (resource === null) throw new NotFoundError("Not found");
    return resource;
  }
}
