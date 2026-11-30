import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Transform, Type } from "class-transformer";
import {
  IsDateString,
  IsInt,
  IsOptional,
  IsString,
  Max,
  MaxLength,
  Min,
  ValidateNested,
} from "class-validator";
import {
  DEFAULT_FEED_PAGE,
  MAX_FEED_PAGE,
} from "../../application/moment-reads.use-cases.js";
import { MAX_CAPTION_LENGTH } from "../../application/create-moment.use-case.js";
import { MomentPlaceDto, trim } from "./create-moment.dto.js";
import { MomentResponseDto } from "./moment-response.dto.js";

/** GET /v1/families/:id/moments query. */
export class FeedQueryDto {
  @ApiPropertyOptional({
    description: "nextCursor from the previous page. Omit for the newest page.",
  })
  @IsOptional()
  @IsString()
  @MaxLength(512)
  cursor?: string;

  @ApiPropertyOptional({
    type: "integer",
    minimum: 1,
    maximum: MAX_FEED_PAGE,
    default: DEFAULT_FEED_PAGE,
  })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(MAX_FEED_PAGE)
  limit?: number;
}

export class FeedPageDto {
  @ApiProperty({
    type: [MomentResponseDto],
    description: "Newest first. Deleted moments are left out.",
  })
  items!: MomentResponseDto[];

  @ApiProperty({
    type: String,
    nullable: true,
    description: "Pass as `cursor` for the next (older) page; null at the end.",
  })
  nextCursor!: string | null;
}

/** PATCH /v1/moments/:id. Omitted fields keep their value. Photos cannot change. */
export class UpdateMomentDto {
  @ApiPropertyOptional({
    type: String,
    nullable: true,
    description: `New caption, at most ${MAX_CAPTION_LENGTH} characters. null or blank removes it.`,
  })
  @IsOptional()
  @Transform(trim)
  @IsString()
  @MaxLength(MAX_CAPTION_LENGTH)
  caption?: string | null;

  @ApiPropertyOptional({
    type: MomentPlaceDto,
    nullable: true,
    description: "New place; null removes it. Never verified.",
  })
  @IsOptional()
  @ValidateNested()
  @Type(() => MomentPlaceDto)
  place?: MomentPlaceDto | null;

  @ApiPropertyOptional({
    format: "date-time",
    description: "New time. At most 5 minutes in the future.",
  })
  @IsOptional()
  @IsDateString({ strict: true })
  momentAt?: string;
}
