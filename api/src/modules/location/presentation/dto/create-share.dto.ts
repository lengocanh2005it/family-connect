import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import {
  IsArray,
  IsNotEmpty,
  IsOptional,
  IsString,
  IsUUID,
  MaxLength,
} from "class-validator";
import {
  ISO_TIMESTAMP_WITH_ZONE,
  ISO_TIMESTAMP_WITH_ZONE_RULE,
  IsIsoTimestampWithZone,
} from "../../../../shared/iso-timestamp.js";

export const COMMAND_ID_MAX_LENGTH = 128;

/** POST /v1/shares – start sharing your location with a family. */
export class CreateShareDto {
  @ApiProperty({
    description: "Family to share with.",
    example: "a1b2c3d4-0000-4000-a000-000000000001",
  })
  @IsUUID()
  @IsNotEmpty()
  familyId!: string;

  @ApiPropertyOptional({
    description: "Recipient user IDs. Omit to share with the whole family.",
    type: [String],
  })
  @IsOptional()
  @IsArray()
  @IsUUID("4", { each: true })
  recipients?: string[];

  @ApiProperty({
    description: `Future time when the share ends. The server preserves the requested time without a duration cap. The owner can stop sharing earlier. ${ISO_TIMESTAMP_WITH_ZONE_RULE}`,
    format: "date-time",
    pattern: ISO_TIMESTAMP_WITH_ZONE.source,
    example: "2026-12-01T00:00:00Z",
  })
  @IsNotEmpty()
  @IsIsoTimestampWithZone()
  expiry!: string;

  @ApiProperty({
    description:
      "Idempotency key (client-generated). Scoped to the caller: another user's key never matches.",
    maxLength: COMMAND_ID_MAX_LENGTH,
    example: "cmd-00000000-0000-4000-a000-000000000099",
  })
  @IsString()
  @IsNotEmpty()
  @MaxLength(COMMAND_ID_MAX_LENGTH)
  commandId!: string;
}
