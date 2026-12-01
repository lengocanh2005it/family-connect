import { applyDecorators } from "@nestjs/common";
import { IsISO8601, Matches } from "class-validator";

/**
 * An ISO-8601 date-time with an explicit zone: `Z` or `±hh:mm`. A time
 * without one would be read in the server's local zone, so it is refused.
 */
export const ISO_TIMESTAMP_WITH_ZONE =
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?(Z|[+-]\d{2}:\d{2})$/;

/** Swagger text for every client timestamp that uses `IsIsoTimestampWithZone`. */
export const ISO_TIMESTAMP_WITH_ZONE_RULE =
  "ISO-8601 date-time with an explicit zone (`Z` or `±hh:mm`); without one, 400 VALIDATION_FAILED.";

/** Validates a client timestamp: a real date-time, with an explicit zone. */
export const IsIsoTimestampWithZone = () =>
  applyDecorators(
    IsISO8601({ strict: true }),
    Matches(ISO_TIMESTAMP_WITH_ZONE, {
      message: "$property must be an ISO-8601 date-time with a zone",
    })
  );
