import { sniffImageType } from "./image-type.js";

const bytes = (...values: number[]) => Uint8Array.from(values);
const text = (value: string) => new TextEncoder().encode(value);

describe("sniffImageType", () => {
  it("recognises JPEG, PNG and WebP by their magic bytes", () => {
    expect(sniffImageType(bytes(0xff, 0xd8, 0xff, 0xe0, 0x00))).toBe(
      "image/jpeg"
    );
    expect(
      sniffImageType(bytes(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0))
    ).toBe("image/png");
    expect(sniffImageType(text("RIFF\x10\x00\x00\x00WEBPVP8 "))).toBe(
      "image/webp"
    );
  });

  it.each([
    ["an empty file", bytes()],
    ["a GIF", text("GIF89a...")],
    ["plain text", text("hello, not a photo")],
    ["a RIFF file that is not WebP", text("RIFF\x10\x00\x00\x00WAVEfmt ")],
    ["a truncated JPEG marker", bytes(0xff, 0xd8)],
  ])("rejects %s", (_name, input) => {
    expect(sniffImageType(input)).toBeNull();
  });
});
