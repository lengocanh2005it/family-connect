import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Transform, Type } from "class-transformer";
import {
  ArrayMaxSize,
  ArrayMinSize,
  ArrayUnique,
  IsArray,
  IsDateString,
  IsNumber,
  IsOptional,
  IsString,
  IsUUID,
  Length,
  Max,
  MaxLength,
  Min,
  ValidateNested,
} from "class-validator";
import {
  MAX_CAPTION_LENGTH,
  MAX_PHOTOS,
} from "../../application/create-moment.use-case.js";

export const trim = ({ value }: { value: unknown }) =>
  typeof value === "string" ? value.trim() : value;

/**
 * A place the author chose (F13). The server stores it as given and never
 * claims it was verified; nothing is taken from the device by default.
 */
export class MomentPlaceDto {
  @ApiProperty({
    description: "What the author calls the place, 1–120 characters.",
    example: "Da Lat",
  })
  @Transform(trim)
  @IsString()
  @Length(1, 120)
  label!: string;

  @ApiPropertyOptional({
    type: Number,
    nullable: true,
    description: "Latitude (WGS 84). Send lat and lon together or not at all.",
    example: 11.94,
  })
  @IsOptional()
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-90)
  @Max(90)
  lat?: number | null;

  @ApiPropertyOptional({
    type: Number,
    nullable: true,
    description: "Longitude (WGS 84). Send lat and lon together or not at all.",
    example: 108.44,
  })
  @IsOptional()
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-180)
  @Max(180)
  lon?: number | null;
}

/** POST /v1/families/:id/moments */
export class CreateMomentDto {
  @ApiProperty({
    format: "uuid",
    description:
      "One UUID per Post tap, reused on every retry. The same requestId never creates a second moment.",
  })
  @IsUUID()
  requestId!: string;

  @ApiProperty({
    type: [String],
    format: "uuid",
    minItems: 1,
    maxItems: MAX_PHOTOS,
    description:
      "Photos the caller uploaded to this family with POST /v1/families/{id}/media, in display order. A photo belongs to one moment only.",
  })
  @IsArray()
  @ArrayMinSize(1)
  @ArrayMaxSize(MAX_PHOTOS)
  @ArrayUnique()
  @IsUUID("all", { each: true })
  mediaIds!: string[];

  @ApiPropertyOptional({
    type: String,
    nullable: true,
    description: `Caption, at most ${MAX_CAPTION_LENGTH} characters after trimming. Empty means none.`,
    example: "Breakfast at the market",
  })
  @IsOptional()
  @Transform(trim)
  @IsString()
  @MaxLength(MAX_CAPTION_LENGTH)
  caption?: string | null;

  @ApiPropertyOptional({
    type: MomentPlaceDto,
    nullable: true,
    description: "Optional place. Never attached by default.",
  })
  @IsOptional()
  @ValidateNested()
  @Type(() => MomentPlaceDto)
  place?: MomentPlaceDto | null;

  @ApiPropertyOptional({
    format: "date-time",
    description:
      "When the moment happened. Defaults to now. At most 5 minutes in the future.",
    example: "2026-12-01T08:00:00Z",
  })
  @IsOptional()
  @IsDateString({ strict: true })
  momentAt?: string;
}
