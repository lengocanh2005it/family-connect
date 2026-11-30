import { Injectable } from "@nestjs/common";
import { ListMyFamiliesUseCase } from "../../family/application/family-management.use-cases.js";
import { ActiveFamilyMemberships } from "../application/realtime-memberships.js";

/** Reads memberships through the family module's application port (active only). */
@Injectable()
export class FamilyModuleMemberships extends ActiveFamilyMemberships {
  constructor(private readonly myFamilies: ListMyFamiliesUseCase) {
    super();
  }

  async listActiveFamilyIds(profileId: string) {
    return (await this.myFamilies.execute(profileId)).map(({ id }) => id);
  }
}
