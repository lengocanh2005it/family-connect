import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Transform } from "class-transformer";
import { IsOptional, IsString, MaxLength } from "class-validator";
import { MAX_DELETION_REASON } from "../../application/privacy.use-cases.js";

export class PrivacyViewerDto {
  @ApiProperty({
    format: "uuid",
    description: "Profile ID of a member who can see this share.",
  })
  userId!: string;

  @ApiProperty({ example: "Mai" })
  displayName!: string;
}

export class MyActiveShareDto {
  @ApiProperty({ format: "uuid" })
  shareId!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ example: "Nguyen family" })
  familyName!: string;

  @ApiProperty({ enum: ["FAMILY", "RECIPIENTS"] })
  visibilityMode!: "FAMILY" | "RECIPIENTS";

  @ApiProperty({ format: "date-time" })
  startedAt!: string;

  @ApiProperty({ format: "date-time" })
  expiresAt!: string;

  @ApiProperty({
    type: [PrivacyViewerDto],
    description:
      "Active members who can read this share's location now: every other member for FAMILY, the chosen recipients still in the family for RECIPIENTS. Data they already saw cannot be withdrawn.",
  })
  viewers!: PrivacyViewerDto[];
}

export class MyPrivacyDto {
  @ApiProperty({
    type: [MyActiveShareDto],
    description:
      "The caller's active, unexpired shares, newest first. Empty when not sharing.",
  })
  shares!: MyActiveShareDto[];
}

export class CreateDeletionRequestDto {
  @ApiPropertyOptional({
    type: String,
    nullable: true,
    maxLength: MAX_DELETION_REASON,
    description: `Optional note, at most ${MAX_DELETION_REASON} characters after trimming.`,
  })
  @IsOptional()
  @Transform(({ value }: { value: unknown }) =>
    typeof value === "string" ? value.trim() : value
  )
  @IsString()
  @MaxLength(MAX_DELETION_REASON)
  reason?: string | null;
}

export class DeletionRequestDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({
    enum: ["PENDING", "DONE"],
    description:
      "PENDING until the team processes it by hand. Nothing is deleted automatically.",
  })
  status!: "PENDING" | "DONE";

  @ApiProperty({ format: "date-time" })
  createdAt!: string;
}
