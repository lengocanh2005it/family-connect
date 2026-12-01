import { BadRequestException, ValidationPipe } from "@nestjs/common";
import { CreateShareDto } from "./create-share.dto.js";
import { PublishLocationDto } from "./publish-location.dto.js";

// Same options as configure-app.ts, so these tests pin what the API enforces.
const pipe = new ValidationPipe({ whitelist: true, transform: true });
const validate = (metatype: new () => object, value: unknown) =>
  pipe.transform(value, { type: "body", metatype });

const sample = (capturedAt: string) => ({
  sampleId: "sample-1",
  lat: 10.77,
  lon: 106.7,
  accuracy: 5,
  capturedAt,
  seq: 1,
});
const share = (expiry: string) => ({
  familyId: "0b6f1c3e-7d2a-4f5b-9c8d-1e2f3a4b5c6d",
  expiry,
  commandId: "cmd-1",
});

// A time without an offset is read in the server's local zone, so the
// client must always say which zone it means.
const withZone = [
  "2026-12-01T08:59:00Z",
  "2026-12-01T08:59:00.123Z",
  "2026-12-01T15:59:00+07:00",
  "2026-12-01T03:59:00-05:00",
];
const withoutZone = [
  "2026-12-01T08:59:00",
  "2026-12-01T08:59:00.123",
  "2026-12-01",
  "2026-12-01T08:59:00+0700",
];

describe.each([
  ["PublishLocationDto.capturedAt", PublishLocationDto, sample],
  ["CreateShareDto.expiry", CreateShareDto, share],
] as const)("%s", (_name, dto, body) => {
  it.each(withZone)("accepts %s", async (time) => {
    await expect(validate(dto, body(time))).resolves.toBeInstanceOf(dto);
  });

  it.each(withoutZone)("rejects %s (no explicit zone)", async (time) => {
    await expect(validate(dto, body(time))).rejects.toBeInstanceOf(
      BadRequestException
    );
  });
});
