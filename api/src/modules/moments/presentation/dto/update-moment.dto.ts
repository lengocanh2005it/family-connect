import { ApiPropertyOptional } from "@nestjs/swagger";
import {
  IsISO8601,
  IsNumber,
  IsOptional,
  IsString,
  Max,
  MaxLength,
  Min,
  ValidateIf,
} from "class-validator";
import {
  MOMENT_CAPTION_MAX_LENGTH,
  MOMENT_PLACE_NAME_MAX_LENGTH,
} from "../../application/moment.repository.js";

export class UpdateMomentDto {
  @ApiPropertyOptional({
    description: "Updated caption. Send null to clear.",
    type: String,
    nullable: true,
    maxLength: MOMENT_CAPTION_MAX_LENGTH,
    example: "Updated sunset caption",
  })
  @IsOptional()
  @ValidateIf((o: UpdateMomentDto) => o.caption !== null)
  @IsString()
  @MaxLength(MOMENT_CAPTION_MAX_LENGTH)
  caption?: string | null;

  @ApiPropertyOptional({
    description: "Updated place name. Send null to clear.",
    type: String,
    nullable: true,
    maxLength: MOMENT_PLACE_NAME_MAX_LENGTH,
    example: "Da Lat Market",
  })
  @IsOptional()
  @ValidateIf((o: UpdateMomentDto) => o.placeName !== null)
  @IsString()
  @MaxLength(MOMENT_PLACE_NAME_MAX_LENGTH)
  placeName?: string | null;

  @ApiPropertyOptional({
    description:
      "Updated latitude (-90..90). Send null with lon=null to clear.",
    type: Number,
    nullable: true,
    minimum: -90,
    maximum: 90,
  })
  @IsOptional()
  @ValidateIf((o: UpdateMomentDto) => o.lat !== null)
  @IsNumber()
  @Min(-90)
  @Max(90)
  lat?: number | null;

  @ApiPropertyOptional({
    description:
      "Updated longitude (-180..180). Send null with lat=null to clear.",
    type: Number,
    nullable: true,
    minimum: -180,
    maximum: 180,
  })
  @IsOptional()
  @ValidateIf((o: UpdateMomentDto) => o.lon !== null)
  @IsNumber()
  @Min(-180)
  @Max(180)
  lon?: number | null;

  @ApiPropertyOptional({
    description: "Updated remembered time (ISO-8601).",
    format: "date-time",
    example: "2026-12-02T09:00:00.000Z",
  })
  @IsOptional()
  @IsISO8601()
  momentAt?: string;
}
