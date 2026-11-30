import { ApiProperty } from "@nestjs/swagger";
import { IsISO8601, IsNumber, Max, Min } from "class-validator";

/**
 * A location taken once on the sender's device (F18). Used in requests and
 * responses. A snapshot is stored as sent and never updated (T09).
 */
export class LocationSnapshotDto {
  @ApiProperty({
    description: "Latitude (WGS 84).",
    minimum: -90,
    maximum: 90,
    example: 12.5,
  })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-90)
  @Max(90)
  lat!: number;

  @ApiProperty({
    description: "Longitude (WGS 84).",
    minimum: -180,
    maximum: 180,
    example: 100.25,
  })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-180)
  @Max(180)
  lon!: number;

  @ApiProperty({
    description: "Horizontal accuracy radius in metres.",
    minimum: 0,
    example: 15,
  })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(0)
  accuracy!: number;

  @ApiProperty({
    description:
      "When the device took the fix (ISO-8601). At most 5 minutes ahead of the server clock, otherwise 400. An old capture time is accepted: the app shows the age.",
    format: "date-time",
    example: "2026-12-01T08:59:00.000Z",
  })
  @IsISO8601({ strict: true })
  capturedAt!: string;
}
