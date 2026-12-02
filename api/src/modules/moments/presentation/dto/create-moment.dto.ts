import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import {
  ArrayMaxSize,
  IsArray,
  IsISO8601,
  IsNumber,
  IsOptional,
  IsString,
  IsUUID,
  Max,
  MaxLength,
  Min,
} from "class-validator";
import {
  MOMENT_CAPTION_MAX_LENGTH,
  MOMENT_MEDIA_MAX_COUNT,
  MOMENT_PLACE_NAME_MAX_LENGTH,
} from "../../application/moment.repository.js";

export class CreateMomentDto {
  @ApiProperty({
    description:
      "Client-generated idempotency key (UUID). Retrying with the same author and requestId returns the existing Moment.",
    format: "uuid",
    example: "0b6f1c3e-7d2a-4f5b-9c8d-1e2f3a4b5c6d",
  })
  @IsUUID()
  requestId!: string;

  @ApiPropertyOptional({
    description: "Optional text caption for the moment.",
    maxLength: MOMENT_CAPTION_MAX_LENGTH,
    example: "Sunset in Da Lat",
  })
  @IsOptional()
  @IsString()
  @MaxLength(MOMENT_CAPTION_MAX_LENGTH)
  caption?: string;

  @ApiPropertyOptional({
    description:
      "Ordered list of uploaded media IDs belonging to the same family and uploader.",
    type: [String],
    format: "uuid",
    maxItems: MOMENT_MEDIA_MAX_COUNT,
    example: ["11111111-1111-4111-8111-111111111111"],
  })
  @IsOptional()
  @IsArray()
  @ArrayMaxSize(MOMENT_MEDIA_MAX_COUNT)
  @IsUUID("all", { each: true })
  mediaIds?: string[];

  @ApiPropertyOptional({
    description: "Optional user-picked place name (never GPS-verified).",
    maxLength: MOMENT_PLACE_NAME_MAX_LENGTH,
    example: "Ho Xuan Huong, Da Lat",
  })
  @IsOptional()
  @IsString()
  @MaxLength(MOMENT_PLACE_NAME_MAX_LENGTH)
  placeName?: string;

  @ApiPropertyOptional({
    description: "Optional latitude (-90..90). Must be paired with lon.",
    minimum: -90,
    maximum: 90,
    example: 11.9404,
  })
  @IsOptional()
  @IsNumber()
  @Min(-90)
  @Max(90)
  lat?: number;

  @ApiPropertyOptional({
    description: "Optional longitude (-180..180). Must be paired with lat.",
    minimum: -180,
    maximum: 180,
    example: 108.4583,
  })
  @IsOptional()
  @IsNumber()
  @Min(-180)
  @Max(180)
  lon?: number;

  @ApiPropertyOptional({
    description:
      "Remembered time of the moment (ISO-8601). Defaults to server time if omitted.",
    format: "date-time",
    example: "2026-12-02T08:00:00.000Z",
  })
  @IsOptional()
  @IsISO8601()
  momentAt?: string;
}
