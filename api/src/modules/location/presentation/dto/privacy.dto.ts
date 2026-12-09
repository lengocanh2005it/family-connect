import { ApiProperty } from "@nestjs/swagger";
import { IsUUID } from "class-validator";

export class StopAllSharingDto {
  @ApiProperty({ format: "uuid" })
  @IsUUID()
  commandId!: string;
}

export class RequestDeletionDto {
  @ApiProperty({ format: "uuid" })
  @IsUUID()
  requestId!: string;
}

export class LocationViewerDto {
  @ApiProperty({ format: "uuid" })
  userId!: string;

  @ApiProperty()
  displayName!: string;
}

export class PrivacyShareDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ enum: ["ACTIVE"] })
  state!: "ACTIVE";

  @ApiProperty({ enum: ["FAMILY", "RECIPIENTS"] })
  visibilityMode!: "FAMILY" | "RECIPIENTS";

  @ApiProperty({
    type: [String],
    description: "Recorded selected recipient Profile IDs; empty for FAMILY.",
  })
  recipients!: string[];

  @ApiProperty({ format: "date-time" })
  startedAt!: string;

  @ApiProperty({ format: "date-time" })
  expiresAt!: string;

  @ApiProperty({ type: [LocationViewerDto] })
  viewers!: LocationViewerDto[];
}

export class PrivacyOverviewDto {
  @ApiProperty({ type: [PrivacyShareDto] })
  sessions!: PrivacyShareDto[];

  @ApiProperty({
    type: [LocationViewerDto],
    description: "Current permitted viewers, deduplicated; not view history.",
  })
  viewers!: LocationViewerDto[];

  @ApiProperty({ format: "date-time" })
  updatedAt!: string;
}

export class DeletionReceiptDto {
  @ApiProperty({
    format: "uuid",
    description:
      "Canonical request ID, including when another ID is retried while pending.",
  })
  requestId!: string;

  @ApiProperty({ enum: ["PENDING", "RESOLVED"] })
  state!: "PENDING" | "RESOLVED";

  @ApiProperty({ format: "date-time" })
  createdAt!: string;

  @ApiProperty({ type: String, format: "date-time", nullable: true })
  resolvedAt!: string | null;
}
