import { ApiProperty } from "@nestjs/swagger";
import { IsISO8601, IsNumber, Matches, Max, Min } from "class-validator";

/**
 * An RFC 3339 time that names its zone. Without `Z` or an offset, the server
 * would read it in its own zone and store the wrong moment for good. Other
 * ISO-8601 shapes (week dates, no separators) are refused: `Date` cannot read them.
 */
const RFC_3339 =
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})$/;

/**
 * A location taken once on the sender's phone (F18), in requests and
 * responses. It is stored as sent and never updated (T09).
 */
export class LocationSnapshotDto {
  @ApiProperty({
    description: "Latitude (WGS 84).",
    minimum: -90,
    maximum: 90,
    example: 10.762622,
  })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-90)
  @Max(90)
  lat!: number;

  @ApiProperty({
    description: "Longitude (WGS 84).",
    minimum: -180,
    maximum: 180,
    example: 106.660172,
  })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(-180)
  @Max(180)
  lon!: number;

  @ApiProperty({
    description: "Horizontal accuracy radius in metres.",
    minimum: 0,
    example: 12.5,
  })
  @IsNumber({ allowNaN: false, allowInfinity: false })
  @Min(0)
  accuracy!: number;

  @ApiProperty({
    description:
      "When the phone took the fix: RFC 3339 with `Z` or an offset such as `+07:00` in a request, always UTC (`Z`, milliseconds) in a response.",
    format: "date-time",
    pattern: RFC_3339.source,
    example: "2026-12-01T08:59:00.000Z",
  })
  @IsISO8601({ strict: true })
  @Matches(RFC_3339, {
    message: "capturedAt must be a full date and time ending in Z or an offset",
  })
  capturedAt!: string;
}
