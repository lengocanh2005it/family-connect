import type { FastifyRequest } from "fastify";
import {
  PayloadTooLargeError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { MAX_MEDIA_SIZE_BYTES } from "../application/upload-media.use-case.js";

/** The bytes of the `file` part of a multipart request, at most 10 MB. */
export async function readImageUpload(req: FastifyRequest): Promise<Buffer> {
  if (!req.isMultipart()) {
    throw new ValidationError("Multipart form-data request is required");
  }
  const part = await req.file();
  if (!part) {
    throw new ValidationError("Image file is required");
  }

  const chunks: Buffer[] = [];
  let totalBytes = 0;
  for await (const chunk of part.file) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    totalBytes += buf.length;
    if (totalBytes > MAX_MEDIA_SIZE_BYTES) {
      throw new PayloadTooLargeError("File exceeds 10 MB limit");
    }
    chunks.push(buf);
  }
  if (part.file.truncated) {
    throw new PayloadTooLargeError("File exceeds 10 MB limit");
  }
  return Buffer.concat(chunks);
}
