import { ApiProperty, PartialType, PickType } from "@nestjs/swagger";
import { Transform } from "class-transformer";
import {
  IsIn,
  IsNumber,
  IsString,
  IsUUID,
  Length,
  Matches,
  Max,
  Min,
} from "class-validator";
import {
  SAVED_PLACE_VISIBILITIES,
  type SavedPlaceVisibility,
} from "../../application/saved-place.repository.js";

const trim = ({ value }: { value: unknown }) =>
  typeof value === "string" ? value.trim() : value;

/** POST /v1/families/:id/places – save a point picked on the map (F08). */
export class CreateSavedPlaceDto {
  @ApiProperty({
    format: "uuid",
    description:
      "Client-generated UUID reused on retry. A retry returns the stored place with 200.",
  })
  @IsUUID()
  requestId!: string;

  @ApiProperty({
    description:
      "1–60 characters after trimming. Unique per creator in the family, ignoring case.",
    example: "Home",
  })
  @Transform(trim)
  @IsString()
  @Length(1, 60)
  @Matches(/^[^\p{Cc}]+$/u, {
    message: "name must not contain control characters",
  })
  name!: string;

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

  @ApiProperty({
    enum: SAVED_PLACE_VISIBILITIES,
    description: "PRIVATE: only the creator sees it. SHARED: every member.",
  })
  @IsIn(SAVED_PLACE_VISIBILITIES)
  visibility!: SavedPlaceVisibility;
}

/** PATCH /v1/families/:id/places/:placeId – send only the fields to change. */
export class UpdateSavedPlaceDto extends PartialType(
  PickType(CreateSavedPlaceDto, ["name", "lat", "lon", "visibility"] as const)
) {}

export class SavedPlaceResponseDto {
  @ApiProperty({ format: "uuid" }) id!: string;
  @ApiProperty({ format: "uuid" }) familyId!: string;
  @ApiProperty({ format: "uuid", description: "The member who saved it." })
  createdBy!: string;
  @ApiProperty() name!: string;
  @ApiProperty() lat!: number;
  @ApiProperty() lon!: number;
  @ApiProperty({ enum: SAVED_PLACE_VISIBILITIES })
  visibility!: SavedPlaceVisibility;
  @ApiProperty({ format: "date-time" }) createdAt!: string;
  @ApiProperty({ format: "date-time" }) updatedAt!: string;
}
