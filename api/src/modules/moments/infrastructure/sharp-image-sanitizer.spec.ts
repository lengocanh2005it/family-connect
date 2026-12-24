import { crc32, deflateSync } from "node:zlib";
import { jest } from "@jest/globals";
import sharp, { type Sharp } from "sharp";
import { ValidationError } from "../../../shared/domain-error.js";
import { SharpImageSanitizer } from "./sharp-image-sanitizer.js";

const GPS_IFD_TAG = 0x8825;

/** True when any TIFF block in the file (EXIF of JPEG, PNG or WebP) points to a GPS IFD. */
function hasGpsIfd(buffer: Buffer): boolean {
  for (let start = 0; start + 10 <= buffer.length; start++) {
    const header = buffer.toString("latin1", start, start + 4);
    if (header !== "II*\0" && header !== "MM\0*") continue;
    const little = header.startsWith("II");
    const u16 = (at: number) =>
      little ? buffer.readUInt16LE(at) : buffer.readUInt16BE(at);
    const u32 = (at: number) =>
      little ? buffer.readUInt32LE(at) : buffer.readUInt32BE(at);
    const ifd0 = start + u32(start + 4);
    if (ifd0 + 2 > buffer.length) continue;
    for (let entry = 0; entry < u16(ifd0); entry++) {
      const at = ifd0 + 2 + entry * 12;
      if (at + 12 > buffer.length) break;
      if (u16(at) === GPS_IFD_TAG) return true;
    }
  }
  return false;
}

function pngChunk(type: string, data: Buffer): Buffer {
  const body = Buffer.concat([Buffer.from(type, "latin1"), data]);
  const length = Buffer.alloc(4);
  length.writeUInt32BE(data.length);
  const checksum = Buffer.alloc(4);
  checksum.writeUInt32BE(crc32(body));
  return Buffer.concat([length, body, checksum]);
}

/** A PNG of a few bytes that declares the given size but carries almost no pixel data. */
function pngDeclaring(width: number, height: number): Buffer {
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header.set([8, 2, 0, 0, 0], 8); // 8-bit RGB
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    pngChunk("IHDR", header),
    pngChunk("IDAT", deflateSync(Buffer.alloc(16))),
    pngChunk("IEND", Buffer.alloc(0)),
  ]);
}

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

  it("turns an EXIF orientation 6 JPEG upright and drops the orientation tag", async () => {
    // Stored 64x48 with a red left half: rotated 90 degrees clockwise, red is on top.
    const half = (r: number, b: number) =>
      sharp({
        create: {
          width: 32,
          height: 48,
          channels: 3,
          background: { r, g: 0, b },
        },
      })
        .png()
        .toBuffer();
    const rotated = await sharp({
      create: { width: 64, height: 48, channels: 3, background: "black" },
    })
      .composite([
        { input: await half(255, 0), left: 0, top: 0 },
        { input: await half(0, 255), left: 32, top: 0 },
      ])
      .jpeg()
      .withMetadata({ orientation: 6 })
      .toBuffer();
    const before = await sharp(rotated).metadata();
    expect([before.width, before.height, before.orientation]).toEqual([
      64, 48, 6,
    ]);

    const sanitized = await sanitizer.sanitize(rotated, "image/jpeg");

    expect([sanitized.width, sanitized.height]).toEqual([48, 64]);
    const after = await sharp(sanitized.buffer).metadata();
    expect([after.width, after.height]).toEqual([48, 64]);
    expect(after.orientation).toBeUndefined();
    expect(after.exif).toBeUndefined();

    const { data, info } = await sharp(sanitized.buffer)
      .raw()
      .toBuffer({ resolveWithObject: true });
    const pixel = (x: number, y: number) => {
      const at = (y * info.width + x) * info.channels;
      return { r: data[at]!, b: data[at + 2]! };
    };
    expect(pixel(24, 8).r).toBeGreaterThan(200);
    expect(pixel(24, 8).b).toBeLessThan(50);
    expect(pixel(24, 56).b).toBeGreaterThan(200);
    expect(pixel(24, 56).r).toBeLessThan(50);
  });

  it.each(["jpeg", "png", "webp"] as const)(
    "leaves no GPS IFD anywhere in a sanitized %s file",
    async (format) => {
      const tagged = await sharp({
        create: { width: 64, height: 48, channels: 3, background: "teal" },
      })
        .toFormat(format)
        .withExif({
          IFD3: {
            GPSLatitudeRef: "N",
            GPSLatitude: "10/1 46/1 0/1",
            GPSLongitudeRef: "E",
            GPSLongitude: "106/1 42/1 0/1",
          },
        })
        .toBuffer();
      expect(hasGpsIfd(tagged)).toBe(true);

      const sanitized = await sanitizer.sanitize(tagged, `image/${format}`);

      expect(hasGpsIfd(sanitized.buffer)).toBe(false);
    }
  );

  it("encodes to the declared type when the content is another valid format", async () => {
    const png = await sharp({
      create: { width: 32, height: 24, channels: 3, background: "teal" },
    })
      .png()
      .toBuffer();

    const sanitized = await sanitizer.sanitize(png, "image/jpeg");

    expect(sanitized.mimeType).toBe("image/jpeg");
    const after = await sharp(sanitized.buffer).metadata();
    expect([after.format, after.width, after.height]).toEqual(["jpeg", 32, 24]);
  });

  it("rejects PNG content behind JPEG magic bytes", async () => {
    const png = await sharp({
      create: { width: 32, height: 24, channels: 3, background: "teal" },
    })
      .png()
      .toBuffer();
    const spoofed = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), png]);

    await expect(sanitizer.sanitize(spoofed, "image/jpeg")).rejects.toThrow(
      ValidationError
    );
  });

  it("rejects an oversized image from its header, before decoding any pixel", async () => {
    // 256 MP would need about 768 MB decoded. toBuffer is the only call that decodes.
    const bomb = pngDeclaring(16_000, 16_000);
    expect(bomb.length).toBeLessThan(200);
    const decode = jest.spyOn(sharp.prototype as Sharp, "toBuffer");

    try {
      await expect(sanitizer.sanitize(bomb, "image/png")).rejects.toThrow(
        ValidationError
      );
      expect(decode).not.toHaveBeenCalled();
    } finally {
      decode.mockRestore();
    }
  });

  it("crops a transparent PNG to a square JPEG on white", async () => {
    const input = await sharp({
      create: {
        width: 90,
        height: 40,
        channels: 4,
        background: { r: 0, g: 0, b: 0, alpha: 0 },
      },
    })
      .png()
      .toBuffer();

    const result = await sanitizer.sanitize(input, "image/jpeg", 32);

    expect([result.width, result.height]).toEqual([32, 32]);
    const [red] = await sharp(result.buffer).raw().toBuffer();
    expect(red).toBeGreaterThan(250);
  });
});
