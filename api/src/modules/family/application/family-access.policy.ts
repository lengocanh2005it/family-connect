import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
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

  // The query must apply the active membership predicate to the returned data.
  async requireAccessible<T>(scopedQuery: Promise<T | null>): Promise<T> {
    const resource = await scopedQuery;
    if (resource === null) throw new NotFoundError("Not found");
    return resource;
  }
}
