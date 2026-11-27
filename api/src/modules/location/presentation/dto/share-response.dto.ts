import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";

/** Returned by POST /shares and PATCH /shares/:id. */
export class ShareResponseDto {
  @ApiProperty({ example: "a1b2c3d4-0000-4000-a000-000000000050" })
  id!: string;

  @ApiProperty({ example: "a1b2c3d4-0000-4000-a000-000000000001" })
  familyId!: string;

  @ApiProperty({ example: "a1b2c3d4-0000-4000-a000-000000000005" })
  ownerUserId!: string;

  /**
   * Share lifecycle state.
   * - ACTIVE: currently sharing
   * - STOPPED: explicitly stopped by the owner (revokedAt is set)
   * - EXPIRED: past expiresAt without being stopped
   */
  @ApiProperty({ enum: ["ACTIVE", "STOPPED", "EXPIRED"], example: "ACTIVE" })
  state!: string;

  /**
   * Who can see the location.
   * - FAMILY: all active family members
   * - RECIPIENTS: only the users listed in `recipients`
   */
  @ApiProperty({ enum: ["FAMILY", "RECIPIENTS"], example: "FAMILY" })
  visibilityMode!: string;

  @ApiProperty({ example: "2026-11-24T09:00:00Z" })
  startedAt!: string;

  @ApiProperty({
    description: "Auto-expiry timestamp (ISO-8601).",
    example: "2026-12-01T00:00:00Z",
  })
  expiresAt!: string;

  @ApiPropertyOptional({
    description: "Revocation timestamp (ISO-8601, null while active).",
    example: null,
    type: String,
    nullable: true,
  })
  revokedAt?: string | null;

  /**
   * Recipient user IDs. Present and non-empty only when visibilityMode === "RECIPIENTS".
   * Empty array (or omitted) when visibilityMode === "FAMILY".
   */
  @ApiPropertyOptional({
    description:
      "Recipient user IDs. Non-empty only when visibilityMode is RECIPIENTS.",
    type: [String],
  })
  recipients?: string[];
}
