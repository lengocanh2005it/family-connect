import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import {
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
    description: "Recipient user IDs. Omit to share with the whole family.",
    type: [String],
  })
  @IsOptional()
  @IsArray()
  @IsUUID("4", { each: true })
  recipients?: string[];

  @ApiProperty({
    description:
      "ISO-8601 auto-expiry timestamp when the share automatically ends. Stored as sent; there is no upper limit on the duration. The owner can stop the share at any time.",
    example: "2026-12-01T00:00:00Z",
  })
  @IsNotEmpty()
  @IsDateString()
  expiry!: string;

  @ApiProperty({
    description: "Idempotency key (client-generated).",
    example: "cmd-00000000-0000-4000-a000-000000000099",
  })
  @IsString()
  @IsNotEmpty()
  commandId!: string;
}
