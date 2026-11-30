import { ApiProperty } from "@nestjs/swagger";
import { SyncPageDto } from "../../../../shared/sync.dto.js";
import {
  familyRoles,
  type FamilyRole,
} from "../../application/family-management.repository.js";

export class FamilyResponseDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty()
  name!: string;
}

export class MyFamilyDto extends FamilyResponseDto {
  @ApiProperty({ enum: familyRoles, enumName: "FamilyRole" })
  role!: FamilyRole;
}

export class FamilyMemberDto {
  @ApiProperty({ format: "uuid" })
  userId!: string;

  @ApiProperty()
  displayName!: string;

  @ApiProperty({ enum: familyRoles, enumName: "FamilyRole" })
  role!: FamilyRole;
}

/** GET /v1/families/:id/members/changes – one page of the member stream. */
export class FamilyMemberChangesDto extends SyncPageDto {
  @ApiProperty({
    type: [FamilyMemberDto],
    description:
      "Active members added or changed since the cursor (role, name). Upsert by userId. Tombstone ids are userIds.",
  })
  changes!: FamilyMemberDto[];
}
