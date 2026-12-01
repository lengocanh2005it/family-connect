import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Allow } from "class-validator";
import { familyInviteTtl } from "../../application/create-family-invite.use-case.js";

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
    format: "uuid",
    description: "Family Invite ID, used to revoke it.",
  })
  id!: string;

  @ApiProperty({
    description: "Single-use Family Invite Token, returned only on creation.",
    pattern: "^[0-9A-HJKMNP-TV-Z]{16}$",
  })
  token!: string;

  @ApiProperty({ type: String, format: "date-time" })
  expiresAt!: string;
}

export class ClaimFamilyInviteDto {
  @ApiProperty({
    type: String,
    description:
      "Family Invite Token from the QR or typed by hand. Case, hyphens and spaces are ignored; O reads as 0 and I or L as 1.",
    example: "0123-4567-89AB-CDEF",
    maxLength: 64,
  })
  @Allow()
  token!: unknown;
}
