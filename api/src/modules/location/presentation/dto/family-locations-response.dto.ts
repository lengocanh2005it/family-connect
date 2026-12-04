import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";

/** A member's latest visible location. */
export class MemberLocationDto {
  @ApiProperty({ description: "Sharing member user ID." })
  userId!: string;

  @ApiProperty({ description: "Share ID associated with this status." })
  shareId!: string;

  @ApiPropertyOptional({
    description:
      "Latitude in decimal degrees (WGS 84), null if no sample received yet.",
    example: 10.762622,
    type: Number,
    nullable: true,
  })
  lat?: number | null;

  @ApiPropertyOptional({
    description:
      "Longitude in decimal degrees (WGS 84), null if no sample received yet.",
    example: 106.660172,
    type: Number,
    nullable: true,
  })
  lon?: number | null;

  @ApiPropertyOptional({
    description:
      "Horizontal accuracy in metres, null if no sample received yet.",
    example: 12.5,
    type: Number,
    nullable: true,
  })
  accuracy?: number | null;

  @ApiPropertyOptional({
    description:
      "Client capture time (ISO-8601), null if no sample received yet.",
    example: "2026-11-24T09:30:00Z",
    type: String,
    nullable: true,
  })
  capturedAt?: string | null;

  @ApiPropertyOptional({
    description:
      "Server receive time (ISO-8601), null if no sample received yet.",
    example: "2026-11-24T09:30:02Z",
    type: String,
    nullable: true,
  })
  receivedAt?: string | null;

  @ApiProperty({
    description: "Server-computed freshness status.",
    enum: ["FRESH", "STALE", "UNKNOWN", "SHARING_OFF"],
  })
  freshness!: string;

  @ApiProperty({
    description: "True when horizontal accuracy exceeds 100 m (ACCURACY_LOW).",
    example: false,
  })
  accuracyLow!: boolean;

  @ApiPropertyOptional({
    description: "Battery level 0–100 (if reported).",
    example: 72,
    type: Number,
    nullable: true,
    minimum: 0,
    maximum: 100,
  })
  batteryPct?: number | null;
}

/** GET /v1/families/:id/locations – visible member locations for the caller. */
export class FamilyLocationsResponseDto {
  @ApiProperty({ description: "Family ID." })
  familyId!: string;

  @ApiProperty({
    description: "Member location and sharing status visible to the caller.",
    type: [MemberLocationDto],
  })
  members!: MemberLocationDto[];
}
