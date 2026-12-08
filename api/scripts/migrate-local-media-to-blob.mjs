import { DefaultAzureCredential } from "@azure/identity";
import { BlobServiceClient } from "@azure/storage-blob";
import { createHash } from "node:crypto";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { PrismaClient } from "@prisma/client";
import { PrismaPg } from "@prisma/adapter-pg";

const required = (name) => {
  const value = process.env[name];
  if (!value) throw new Error(`${name} is required`);
  return value;
};

const mediaRoot = path.resolve(required("MEDIA_ROOT"));
const account = required("AZURE_STORAGE_ACCOUNT_NAME");
const container = required("AZURE_STORAGE_CONTAINER_NAME");
const service = new BlobServiceClient(
  `https://${account}.blob.core.windows.net`,
  new DefaultAzureCredential()
);
const blobs = service.getContainerClient(container);
const prisma = new PrismaClient({
  adapter: new PrismaPg({ connectionString: required("DATABASE_URL") }),
});

const safePath = (storagePath) => {
  if (!storagePath || path.isAbsolute(storagePath)) {
    throw new Error(`Invalid storage path: ${storagePath}`);
  }
  const resolved = path.resolve(mediaRoot, storagePath);
  if (!resolved.startsWith(`${mediaRoot}${path.sep}`)) {
    throw new Error(`Path traversal detected: ${storagePath}`);
  }
  return resolved;
};

try {
  const media = await prisma.mediaObject.findMany({
    select: { storage_path: true, mime_type: true, size_bytes: true },
    orderBy: { created_at: "asc" },
  });
  let migrated = 0;
  for (const item of media) {
    const localPath = safePath(item.storage_path);
    const bytes = await readFile(localPath);
    const sha256 = createHash("sha256").update(bytes).digest("hex");
    if (item.size_bytes !== bytes.length) {
      throw new Error(`File size differs from database: ${item.storage_path}`);
    }
    const blob = blobs.getBlockBlobClient(item.storage_path);
    if (!(await blob.exists())) {
      await blob.uploadData(bytes, {
        conditions: { ifNoneMatch: "*" },
        metadata: { sha256 },
        blobHTTPHeaders: { blobContentType: item.mime_type },
      });
    }
    const properties = await blob.getProperties();
    const downloaded = await blob.downloadToBuffer(0, undefined, {
      conditions: { ifMatch: properties.etag },
    });
    const downloadedSha256 = createHash("sha256").update(downloaded).digest("hex");
    if (
      properties.contentLength !== bytes.length ||
      downloadedSha256 !== sha256
    ) {
      throw new Error(`Blob verification failed: ${item.storage_path}`);
    }
    migrated += 1;
  }
  console.log(JSON.stringify({ total: media.length, migrated }));
} finally {
  await prisma.$disconnect();
}
