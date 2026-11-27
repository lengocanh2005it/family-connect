import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyRepository, FamilySummary } from "./family.repository.js";

@Injectable()
export class FamilyAccessPolicy {
  constructor(private readonly families: FamilyRepository) {}

  async getFamilyForActiveMember(
    profileId: string,
    familyId: string
  ): Promise<FamilySummary> {
    const family = await this.families.findForActiveMember(familyId, profileId);
    if (!family) throw new NotFoundError("Not found");
    return family;
  }
}
