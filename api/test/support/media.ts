import sharp from "sharp";
import { clientHeaders } from "./test-app.js";

/** A small, valid JPEG with no metadata. */
export function tinyJpeg(): Promise<Buffer> {
  return sharp({
    create: { width: 4, height: 3, channels: 3, background: "#4477aa" },
  })
    .jpeg()
    .toBuffer();
}

/**
 * Uploads a photo through `POST /v1/families/:id/media` and returns the
 * response, so a test can check the status before reading the id.
 */
export async function uploadPhoto(
  url: string,
  token: string,
  familyId: string,
  bytes?: Uint8Array
): Promise<Response> {
  const form = new FormData();
  const file = Buffer.from(bytes ?? (await tinyJpeg()));
  form.append("file", new Blob([file], { type: "image/jpeg" }), "photo.jpg");
  return fetch(`${url}/v1/families/${familyId}/media`, {
    method: "POST",
    headers: { ...clientHeaders, Authorization: `Bearer ${token}` },
    body: form,
  });
}
