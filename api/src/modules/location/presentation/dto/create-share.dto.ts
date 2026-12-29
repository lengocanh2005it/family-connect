import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import {
  ArrayMinSize,
  IsArray,
  IsDateString,
  IsNotEmpty,
  IsOptional,
  IsString,
  IsUUID,
} from "class-validator";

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
    description:
      "Recipient user IDs. Omit to share with the whole family; if provided, the list must not be empty.",
    type: [String],
  })
  @IsOptional()
  @IsArray()
  @ArrayMinSize(1)
  @IsUUID("4", { each: true })
  recipients?: string[];

  @ApiProperty({
    description:
      "Future ISO-8601 timestamp when the share ends. The server preserves the requested time without a duration cap. The owner can stop sharing earlier.",
    format: "date-time",
    example: "2026-12-01T00:00:00Z",
  })
  @IsNotEmpty()
  @IsDateString({ strict: true })
  expiry!: string;

  @ApiProperty({
    description:
      "Idempotency key (client-generated). A retry with the same key, familyId and expiry returns the original share; a different familyId or expiry returns 409 COMMAND_ID_CONFLICT; a key already used by another user returns 404. Recipients are not compared, because PATCH and member removal change them after creation.",
    example: "cmd-00000000-0000-4000-a000-000000000099",
  })
  @IsString()
  @IsNotEmpty()
  commandId!: string;
}
