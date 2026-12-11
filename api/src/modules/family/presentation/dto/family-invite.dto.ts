import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Allow, IsString } from "class-validator";
import { familyInviteTtl } from "../../application/create-family-invite.use-case.js";
import { familyInviteTokenPattern } from "../../application/family-invite-token.js";

export class CreateFamilyInviteDto {
  @ApiPropertyOptional({
    type: "integer",
    description: "Lifetime in seconds.",
    minimum: familyInviteTtl.min,
    maximum: familyInviteTtl.max,
    default: familyInviteTtl.default,
  })
  @Allow()
  ttl?: unknown;
}

export class FamilyInviteDto {
  @ApiProperty({
    description: "Single-use Family Invite Token, returned only on creation.",
    pattern: familyInviteTokenPattern,
  })
  token!: string;

  @ApiProperty({ type: String, format: "date-time" })
  expiresAt!: string;
}

export class FamilyInviteSummaryDto {
  @ApiProperty({ type: String, format: "uuid" })
  id!: string;

  @ApiProperty({ type: String, format: "date-time" })
  createdAt!: string;

  @ApiProperty({ type: String, format: "date-time" })
  expiresAt!: string;

  @ApiProperty({ type: String, format: "date-time", nullable: true })
  revokedAt!: string | null;
}

export class ClaimFamilyInviteDto {
  @ApiProperty({
    description:
      "Family Invite Token. Surrounding whitespace and hyphens are ignored. ASCII letter case is ignored, O is read as 0, and I and L are read as 1. The normalized token has 16 Crockford Base32 characters.",
  })
  @IsString()
  token!: string;
}

export class FamilyInvitePreviewDto {
  @ApiProperty()
  familyName!: string;

  @ApiProperty()
  inviterName!: string;

  @ApiProperty({ type: String, format: "date-time" })
  expiresAt!: string;
}
