import { ApiProperty } from "@nestjs/swagger";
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
