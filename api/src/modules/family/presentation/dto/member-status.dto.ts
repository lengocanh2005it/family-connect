import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import {
  IsInt,
  IsOptional,
  IsString,
  Matches,
  Max,
  MaxLength,
  Min,
} from "class-validator";

export class SetMemberStatusDto {
  @ApiProperty({
    description: "Quick status text shown to the Family. Trimmed server-side.",
    maxLength: 40,
  })
  @IsString()
  @Matches(/\S/)
  @MaxLength(40)
  text!: string;

  @ApiPropertyOptional({
    description:
      "Optional emoji shown with the status. Omit to clear a previous emoji.",
    maxLength: 32,
    nullable: true,
  })
  @IsOptional()
  @IsString()
  @Matches(/\S/)
  @MaxLength(32)
  emoji?: string | null;

  @ApiProperty({
    description:
      "Lifetime in seconds. The server computes statusExpiresAt from it.",
    minimum: 60,
    maximum: 86400,
    type: "integer",
  })
  @IsInt()
  @Min(60)
  @Max(86400)
  ttlSeconds!: number;
}

export class MemberStatusDto {
  @ApiProperty({ type: String, nullable: true })
  statusText!: string | null;

  @ApiProperty({ type: String, nullable: true })
  statusEmoji!: string | null;

  @ApiProperty({ type: String, format: "date-time", nullable: true })
  statusExpiresAt!: string | null;
}
