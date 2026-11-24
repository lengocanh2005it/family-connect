import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import {
  IsDateString,
  IsInt,
  IsNotEmpty,
  IsNumber,
  IsOptional,
  IsString,
  Max,
  Min,
} from "class-validator";

/** PUT /v1/shares/:id/location – push a location sample. */
export class PublishLocationDto {
  @ApiProperty({
    description: "Client sample ID for deduplication.",
    example: "sample-00001",
  })
  @IsString()
  @IsNotEmpty()
  sampleId!: string;

  @ApiProperty({ description: "Latitude (WGS 84).", example: 10.762622 })
  @IsNumber()
  @Min(-90)
  @Max(90)
  lat!: number;

  @ApiProperty({ description: "Longitude (WGS 84).", example: 106.660172 })
  @IsNumber()
  @Min(-180)
  @Max(180)
  lon!: number;

  @ApiProperty({ description: "Horizontal accuracy (metres).", example: 12.5 })
  @IsNumber()
  @Min(0)
  accuracy!: number;

  @ApiProperty({
    description: "Client capture time (ISO-8601).",
    example: "2026-11-24T09:30:00Z",
  })
  @IsDateString()
  capturedAt!: string;

  @ApiProperty({
    description: "Monotonic sequence number within this share.",
    example: 42,
  })
  @IsInt()
  @Min(0)
  seq!: number;

  @ApiPropertyOptional({
    description: "Battery level 0–100. Out-of-range → 400.",
    example: 72,
    minimum: 0,
    maximum: 100,
  })
  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(100)
  batteryPct?: number;
}
