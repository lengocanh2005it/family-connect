import { ApiProperty } from "@nestjs/swagger";
import { IsNumber, Max, Min } from "class-validator";
import {
  ISO_TIMESTAMP_WITH_ZONE,
  ISO_TIMESTAMP_WITH_ZONE_RULE,
  IsIsoTimestampWithZone,
} from "../../../../shared/iso-timestamp.js";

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
    description: `When the device took the fix. ${ISO_TIMESTAMP_WITH_ZONE_RULE} At most 5 minutes ahead of the server clock, otherwise 400. An old capture time is accepted: the app shows the age.`,
    format: "date-time",
    pattern: ISO_TIMESTAMP_WITH_ZONE.source,
    example: "2026-12-01T08:59:00.000Z",
  })
  @IsIsoTimestampWithZone()
  capturedAt!: string;
}
