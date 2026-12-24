import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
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

  @ApiProperty({
    description:
      "Opaque; changes with every new profile picture, null without one. The picture is at `GET /v1/profiles/{id}/avatar`.",
    type: String,
    nullable: true,
  })
  avatarVersion!: string | null;

  @ApiProperty({ enum: familyRoles, enumName: "FamilyRole" })
  role!: FamilyRole;

  @ApiPropertyOptional({
    description: "Quick status text, null when unset or expired.",
    type: String,
    nullable: true,
  })
  statusText?: string | null;

  @ApiPropertyOptional({
    description: "Quick status emoji, null when unset or expired.",
    type: String,
    nullable: true,
  })
  statusEmoji?: string | null;

  @ApiPropertyOptional({
    description: "Quick status expiry, null when unset or expired.",
    type: String,
    format: "date-time",
    nullable: true,
  })
  statusExpiresAt?: string | null;
}
