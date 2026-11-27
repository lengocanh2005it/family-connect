import { Injectable } from "@nestjs/common";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import { FamilySummary } from "./family.repository.js";

@Injectable()
export class GetFamilyUseCase {
  constructor(private readonly familyAccess: FamilyAccessPolicy) {}

  execute(profileId: string, familyId: string): Promise<FamilySummary> {
    return this.familyAccess.getFamilyForActiveMember(profileId, familyId);
  }
}
