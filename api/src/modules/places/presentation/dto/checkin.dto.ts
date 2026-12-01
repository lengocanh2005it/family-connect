import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Type } from "class-transformer";
import {
  IsDateString,
  IsIn,
  IsInt,
  IsNumber,
  IsOptional,
  IsString,
  IsUUID,
  Max,
  Min,
  ValidateNested,
} from "class-validator";
import {
  CHECKIN_TYPES,
  type CheckinType,
} from "../../application/checkin.repository.js";

/** The phone's current fix. Used only to decide VERIFIED, never stored. */
export class CheckinFixDto {
  @ApiProperty({ description: "Latitude (WGS 84).", example: 10.762622 })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-90)
  @Max(90)
  lat!: number;

  @ApiProperty({ description: "Longitude (WGS 84).", example: 106.660172 })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-180)
  @Max(180)
  lon!: number;

  @ApiProperty({ description: "Horizontal accuracy in metres.", example: 12 })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(0)
  accuracy!: number;

  @ApiProperty({ description: "When the phone captured the fix (ISO 8601)." })
  @IsDateString({ strict: true })
  capturedAt!: string;
}

/**
 * POST /v1/families/:id/checkins (F09). There is deliberately no `source` or
 * `verification`: the server sets them, and the global ValidationPipe strips
 * forged ones.
 */
export class CreateCheckinDto {
  @ApiProperty({
    format: "uuid",
    description:
      "Client-generated UUID, reused by outbox retries. A retry returns the stored check-in with 200.",
  })
  @IsUUID()
  requestId!: string;

  @ApiProperty({
    format: "uuid",
    description: "A saved place the caller can see.",
  })
  @IsUUID()
  placeId!: string;

  @ApiProperty({
    enum: CHECKIN_TYPES,
    description: "IN to arrive, OUT to leave.",
  })
  @IsIn(CHECKIN_TYPES)
  type!: CheckinType;

  @ApiPropertyOptional({
    type: CheckinFixDto,
    description:
      "Send only if the user allowed location. Without a good, recent fix near the place the check-in is UNVERIFIED.",
  })
  @IsOptional()
  @ValidateNested()
  @Type(() => CheckinFixDto)
  fix?: CheckinFixDto;
}

/** GET /v1/families/:id/checkins – one page of the timeline. */
export class ListCheckinsQueryDto {
  @ApiPropertyOptional({
    description:
      "Opaque cursor from `nextCursor` of the previous page. Omit for the newest page.",
  })
  @IsOptional()
  @IsString()
  cursor?: string;

  @ApiPropertyOptional({ minimum: 1, maximum: 100, default: 30 })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(100)
  limit?: number;
}

export class CheckinResponseDto {
  @ApiProperty({ format: "uuid" }) id!: string;
  @ApiProperty({ format: "uuid" }) familyId!: string;
  @ApiProperty({ format: "uuid", description: "The member who checked in." })
  userId!: string;
  @ApiProperty({ format: "uuid" }) placeId!: string;
  @ApiProperty() placeName!: string;
  @ApiProperty({ format: "uuid" }) requestId!: string;
  @ApiProperty({ enum: CHECKIN_TYPES }) type!: CheckinType;

  @ApiProperty({
    enum: ["MANUAL"],
    description:
      "Always MANUAL: never shown as an OS-confirmed geofence event. Clients must tolerate new values.",
  })
  source!: "MANUAL";

  @ApiProperty({
    enum: ["VERIFIED", "UNVERIFIED"],
    description:
      "Decided by the server: VERIFIED only when the submitted fix was recent, accurate and near the place.",
  })
  verification!: "VERIFIED" | "UNVERIFIED";

  @ApiProperty({ format: "date-time", description: "Server time." })
  createdAt!: string;
}

export class CheckinPageResponseDto {
  @ApiProperty({ type: [CheckinResponseDto] }) items!: CheckinResponseDto[];

  @ApiProperty({
    type: String,
    nullable: true,
    description: "Cursor for the next (older) page. Null on the last page.",
  })
  nextCursor!: string | null;
}
