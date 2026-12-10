import {
  ApiProperty,
  ApiPropertyOptional,
  OmitType,
  PartialType,
} from "@nestjs/swagger";
import { Transform, Type } from "class-transformer";
import {
  IsIn,
  IsInt,
  IsLatitude,
  IsLongitude,
  IsNumber,
  IsString,
  IsUUID,
  Length,
  Max,
  MaxLength,
  Min,
  ValidateIf,
} from "class-validator";
import {
  CHECKIN_TYPES,
  PLACE_VISIBILITIES,
} from "../../application/saved-places.repository.js";
import type {
  CheckinType,
  PlaceVisibility,
} from "../../application/saved-places.repository.js";

const whenProvided = (_: object, value: unknown) => value !== undefined;

export class PlaceInputDto {
  @ApiProperty({ minLength: 1, maxLength: 100 })
  @Transform(({ value }) => (typeof value === "string" ? value.trim() : value))
  @IsString()
  @Length(1, 100)
  name!: string;

  @ApiPropertyOptional({ maxLength: 500 })
  @ValidateIf(whenProvided)
  @IsString()
  @MaxLength(500)
  description?: string;

  @ApiProperty({ minimum: -90, maximum: 90 })
  @IsNumber()
  @IsLatitude()
  lat!: number;

  @ApiProperty({ minimum: -180, maximum: 180 })
  @IsNumber()
  @IsLongitude()
  lon!: number;

  @ApiProperty({
    minimum: 1,
    maximum: 10000,
    description: "Metres",
    type: "integer",
  })
  @IsInt()
  @Min(1)
  @Max(10000)
  radius!: number;

  @ApiProperty({ enum: PLACE_VISIBILITIES })
  @IsIn(PLACE_VISIBILITIES)
  visibility!: PlaceVisibility;
}

export class UpdatePlaceDto extends PartialType(PlaceInputDto, {
  skipNullProperties: false,
}) {}

export class PlaceResponseDto extends OmitType(PlaceInputDto, ["description"]) {
  @ApiProperty({ type: String, nullable: true, maxLength: 500 })
  description!: string | null;

  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ format: "uuid" })
  createdBy!: string;

  @ApiProperty()
  createdAt!: Date;
}

export class CreateCheckinDto {
  @ApiProperty({ format: "uuid" })
  @IsUUID()
  placeId!: string;

  @ApiProperty({
    format: "uuid",
    description: "Reuse for retries of the same action.",
  })
  @IsUUID()
  requestId!: string;

  @ApiProperty({ enum: CHECKIN_TYPES })
  @IsIn(CHECKIN_TYPES)
  type!: CheckinType;

  @ApiProperty({ enum: ["MANUAL"] })
  @IsIn(["MANUAL"])
  source!: "MANUAL";

  @ApiPropertyOptional({ minimum: -90, maximum: 90 })
  @ValidateIf(whenProvided)
  @IsNumber()
  @IsLatitude()
  lat?: number;

  @ApiPropertyOptional({ minimum: -180, maximum: 180 })
  @ValidateIf(whenProvided)
  @IsNumber()
  @IsLongitude()
  lon?: number;

  @ApiPropertyOptional({
    minimum: 0,
    description: "Horizontal accuracy in metres.",
  })
  @ValidateIf(whenProvided)
  @IsNumber()
  @Min(0)
  accuracy?: number;
}

export class CheckinResponseDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ format: "uuid" })
  userId!: string;

  @ApiProperty({ type: String, format: "uuid", nullable: true })
  placeId!: string | null;

  @ApiProperty({ enum: CHECKIN_TYPES })
  type!: CheckinType;

  @ApiProperty({ enum: ["MANUAL"] })
  source!: "MANUAL";

  @ApiProperty({
    enum: ["VERIFIED", "UNVERIFIED"],
    description: "Server-evaluated proximity of the submitted fix.",
  })
  verification!: "VERIFIED" | "UNVERIFIED";

  @ApiProperty()
  createdAt!: Date;
}

export class CheckinQueryDto {
  @ApiPropertyOptional({ format: "uuid" })
  @ValidateIf(whenProvided)
  @IsUUID()
  cursor?: string;

  @ApiPropertyOptional({
    type: "integer",
    minimum: 1,
    maximum: 100,
    default: 20,
  })
  @ValidateIf(whenProvided)
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(100)
  limit?: number;
}

export class CheckinPageDto {
  @ApiProperty({ type: [CheckinResponseDto] })
  items!: CheckinResponseDto[];

  @ApiProperty({ type: String, format: "uuid", nullable: true })
  nextCursor!: string | null;
}
