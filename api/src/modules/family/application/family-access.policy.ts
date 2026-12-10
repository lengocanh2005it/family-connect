import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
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

  /** Locks the Family, then Profiles by UUID, before checking active memberships. */
  async requireActiveMembersInTransaction(
    tx: TransactionContext,
    familyId: string,
    profileIds: string[]
  ): Promise<void> {
    if (!(await this.families.lockFamily(tx, familyId))) {
      throw new NotFoundError("Not found");
    }
    const ids = [...new Set(profileIds.map((id) => id.toLowerCase()))].sort();
    for (const profileId of ids) await this.families.lockProfile(tx, profileId);
    for (const profileId of ids) {
      const role = await this.families.findActiveMembershipRole(
        tx,
        familyId,
        profileId
      );
      if (role === null) throw new NotFoundError("Not found");
    }
  }

  // The query must apply the active membership predicate to the returned data.
  async requireAccessible<T>(scopedQuery: Promise<T | null>): Promise<T> {
    const resource = await scopedQuery;
    if (resource === null) throw new NotFoundError("Not found");
    return resource;
  }
}
