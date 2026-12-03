import {
  detectImageFormat,
  extensionForMimeType,
  MAX_MEDIA_SIZE_BYTES,
} from "./media-format.js";

describe("media-format", () => {
  it("defines a 10 MB hard size limit", () => {
    expect(MAX_MEDIA_SIZE_BYTES).toBe(10 * 1024 * 1024);
  });

  it("detects JPEG from magic bytes", () => {
    const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46]);
    expect(detectImageFormat(jpeg)).toBe("image/jpeg");
    expect(extensionForMimeType("image/jpeg")).toBe("jpg");
  });

  it("detects PNG from magic bytes", () => {
    const png = Buffer.from([
      0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d,
    ]);
    expect(detectImageFormat(png)).toBe("image/png");
    expect(extensionForMimeType("image/png")).toBe("png");
  });

  it("detects WebP from RIFF....WEBP magic bytes", () => {
    const webp = Buffer.from([
      0x52,
      0x49,
      0x46,
      0x46, // RIFF
      0x24,
      0x00,
      0x00,
      0x00, // size
      0x57,
      0x45,
      0x42,
      0x50, // WEBP
      0x56,
      0x50,
      0x38,
      0x20, // VP8
    ]);
    expect(detectImageFormat(webp)).toBe("image/webp");
    expect(extensionForMimeType("image/webp")).toBe("webp");
  });

  it("rejects text, empty, or spoofed buffers", () => {
    expect(detectImageFormat(Buffer.alloc(0))).toBeNull();
    expect(detectImageFormat(Buffer.from("hello world"))).toBeNull();
    // RIFF WAVE (audio) must not be detected as WebP
    const wav = Buffer.from([
      0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00, 0x57, 0x41, 0x56, 0x45,
    ]);
    expect(detectImageFormat(wav)).toBeNull();
    // GIF89a is not in the allowed list
    const gif = Buffer.from("GIF89a\x01\x00\x01\x00");
    expect(detectImageFormat(gif)).toBeNull();
  });
});
