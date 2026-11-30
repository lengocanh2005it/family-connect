import sharp from "sharp";
import { UnsupportedMediaTypeError } from "../../../shared/domain-error.js";
import { SharpImageSanitizer } from "./sharp-image-sanitizer.js";

// Synthetic coordinates only (AGENTS.md: no real data).
const GPS_EXIF = {
  IFD0: { Make: "TestCam", Model: "Synthetic" },
  IFD3: {
    GPSLatitudeRef: "N",
    GPSLatitude: "10/1 46/1 0/1",
    GPSLongitudeRef: "E",
    GPSLongitude: "106/1 41/1 0/1",
  },
};

function base(width = 8, height = 6) {
  return sharp({
    create: { width, height, channels: 3, background: "#3366aa" },
  });
}

describe("SharpImageSanitizer", () => {
  const sanitizer = new SharpImageSanitizer();

  it.each([
    ["image/jpeg", base().jpeg()],
    ["image/png", base().png()],
    ["image/webp", base().webp()],
  ] as const)(
    "drops GPS and all other EXIF from a %s",
    async (type, pipeline) => {
      const input = await pipeline.withExif(GPS_EXIF).toBuffer();
      const before = await sharp(input).metadata();
      expect(before.exif?.includes(Buffer.from("TestCam"))).toBe(true);

      const clean = await sanitizer.reencode(input, type);
      const after = await sharp(Buffer.from(clean.bytes)).metadata();

      expect(after.format).toBe(type.split("/")[1]);
      expect(after.exif).toBeUndefined();
      expect(after.xmp).toBeUndefined();
      expect(clean).toMatchObject({ width: 8, height: 6 });
    }
  );

  it("bakes the EXIF orientation into the pixels before dropping it", async () => {
    // Orientation 6 = rotate 90° clockwise to display.
    const input = await base(8, 6)
      .jpeg()
      .withMetadata({ orientation: 6 })
      .toBuffer();

    const clean = await sanitizer.reencode(input, "image/jpeg");

    expect(clean).toMatchObject({ width: 6, height: 8 });
    expect(
      (await sharp(Buffer.from(clean.bytes)).metadata()).orientation
    ).toBeUndefined();
  });

  it("rejects bytes that start like a JPEG but do not decode", async () => {
    const fake = Uint8Array.from([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 4]);

    await expect(sanitizer.reencode(fake, "image/jpeg")).rejects.toBeInstanceOf(
      UnsupportedMediaTypeError
    );
  });
});
