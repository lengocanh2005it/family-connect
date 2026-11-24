import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";

/** Returned by POST /shares and PATCH /shares/:id. */
export class ShareResponseDto {
  @ApiProperty({ example: "a1b2c3d4-0000-4000-a000-000000000050" })
  id!: string;

  @ApiProperty({ example: "a1b2c3d4-0000-4000-a000-000000000001" })
  familyId!: string;

  @ApiProperty({ example: "a1b2c3d4-0000-4000-a000-000000000005" })
  ownerUserId!: string;

  @ApiProperty({ enum: ["ACTIVE", "EXPIRED", "REVOKED"], example: "ACTIVE" })
  state!: string;

  @ApiProperty({ enum: ["FAMILY", "SELECTED"], example: "FAMILY" })
  visibilityMode!: string;

  @ApiProperty({ example: "2026-11-24T09:00:00Z" })
  startedAt!: string;

  @ApiPropertyOptional({
    description: "Auto-expiry timestamp (ISO-8601).",
    example: "2026-12-01T00:00:00Z",
    type: String,
    nullable: true,
  })
  expiresAt?: string | null;

  @ApiPropertyOptional({
    description: "Revocation timestamp (ISO-8601, null while active).",
    example: null,
    type: String,
    nullable: true,
  })
  revokedAt?: string | null;

  @ApiPropertyOptional({
    description: "Recipients when SELECTED.",
    type: [String],
  })
  recipients?: string[];
}
