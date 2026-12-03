import sharp from "sharp";
import { ValidationError } from "../../../shared/domain-error.js";
import { SharpImageSanitizer } from "./sharp-image-sanitizer.js";

describe("SharpImageSanitizer", () => {
  const sanitizer = new SharpImageSanitizer();

  it("strips all EXIF and GPS tags from a JPEG while preserving valid dimensions", async () => {
    const inputWithExifAndGps = await sharp({
      create: {
        width: 64,
        height: 48,
        channels: 3,
        background: { r: 120, g: 180, b: 220 },
      },
    })
      .jpeg()
      .withExif({
        IFD0: {
          Make: "SyntheticPhone",
          Model: "TestModel-99",
        },
        IFD3: {
          GPSLatitudeRef: "N",
          GPSLatitude: "10/1 46/1 0/1",
          GPSLongitudeRef: "E",
          GPSLongitude: "106/1 42/1 0/1",
        },
      })
      .toBuffer();

    const beforeMeta = await sharp(inputWithExifAndGps).metadata();
    expect(beforeMeta.exif).toBeDefined();
    expect(inputWithExifAndGps.includes("SyntheticPhone")).toBe(true);

    const sanitized = await sanitizer.sanitize(
      inputWithExifAndGps,
      "image/jpeg"
    );

    expect(sanitized.mimeType).toBe("image/jpeg");
    expect(sanitized.sizeBytes).toBe(sanitized.buffer.length);
    expect(sanitized.width).toBe(64);
    expect(sanitized.height).toBe(48);

    const afterMeta = await sharp(sanitized.buffer).metadata();
    expect(afterMeta.format).toBe("jpeg");
    expect(afterMeta.width).toBe(64);
    expect(afterMeta.height).toBe(48);
    expect(afterMeta.exif).toBeUndefined();
    expect(afterMeta.xmp).toBeUndefined();
    expect(afterMeta.iptc).toBeUndefined();
    expect(sanitized.buffer.includes("SyntheticPhone")).toBe(false);
    expect(sanitized.buffer.includes("TestModel-99")).toBe(false);
  });

  it("re-encodes PNG and WebP without metadata", async () => {
    const pngInput = await sharp({
      create: {
        width: 32,
        height: 32,
        channels: 4,
        background: { r: 10, g: 20, b: 30, alpha: 1 },
      },
    })
      .png()
      .withExif({ IFD0: { Make: "SyntheticPNGCam" } })
      .toBuffer();

    const sanitizedPng = await sanitizer.sanitize(pngInput, "image/png");
    expect(sanitizedPng.mimeType).toBe("image/png");
    expect(sanitizedPng.width).toBe(32);
    expect(sanitizedPng.height).toBe(32);
    expect((await sharp(sanitizedPng.buffer).metadata()).exif).toBeUndefined();

    const webpInput = await sharp({
      create: {
        width: 40,
        height: 20,
        channels: 3,
        background: { r: 200, g: 100, b: 50 },
      },
    })
      .webp()
      .withExif({ IFD0: { Make: "SyntheticWebPCam" } })
      .toBuffer();

    const sanitizedWebp = await sanitizer.sanitize(webpInput, "image/webp");
    expect(sanitizedWebp.mimeType).toBe("image/webp");
    expect(sanitizedWebp.width).toBe(40);
    expect(sanitizedWebp.height).toBe(20);
    expect((await sharp(sanitizedWebp.buffer).metadata()).exif).toBeUndefined();
  });

  it("rejects corrupt buffers that only spoof magic bytes", async () => {
    const fakeJpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x00, 0x00]);
    await expect(sanitizer.sanitize(fakeJpeg, "image/jpeg")).rejects.toThrow(
      ValidationError
    );
  });

  it("rejects images whose decoded pixel count exceeds the limit", async () => {
    // 7000x7000 solid PNG compresses well below 10 MiB but declares 49 MP (> 40 MP limit).
    const hugePng = await sharp({
      create: {
        width: 7000,
        height: 7000,
        channels: 3,
        background: { r: 0, g: 0, b: 0 },
      },
    })
      .png({ compressionLevel: 9 })
      .toBuffer();

    await expect(sanitizer.sanitize(hugePng, "image/png")).rejects.toThrow(
      ValidationError
    );
  });

  it("rejects images whose single dimension exceeds the maximum width or height", async () => {
    const widePng = await sharp({
      create: {
        width: 17000,
        height: 1,
        channels: 3,
        background: { r: 0, g: 0, b: 0 },
      },
    })
      .png({ compressionLevel: 9 })
      .toBuffer();

    await expect(sanitizer.sanitize(widePng, "image/png")).rejects.toThrow(
      ValidationError
    );
  });
});
