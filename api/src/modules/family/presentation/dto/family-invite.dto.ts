import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { IsInt, Max, Min, ValidateIf } from "class-validator";
import { familyInviteTtl } from "../../application/create-family-invite.use-case.js";

export class CreateFamilyInviteDto {
  @ApiPropertyOptional({
    type: "integer",
    description: "Lifetime in seconds.",
    minimum: familyInviteTtl.min,
    maximum: familyInviteTtl.max,
    default: familyInviteTtl.default,
  })
  @ValidateIf((_object, value: unknown) => value !== undefined)
  @IsInt()
  @Min(familyInviteTtl.min)
  @Max(familyInviteTtl.max)
  ttl?: number;
}

export class FamilyInviteDto {
  @ApiProperty({
    description: "Single-use Family Invite Token, returned only on creation.",
    pattern: "^[0-9A-HJKMNP-TV-Z]{16}$",
  })
  token!: string;

  @ApiProperty({ type: String, format: "date-time" })
  expiresAt!: string;
}
