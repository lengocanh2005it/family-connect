import { DefaultAzureCredential } from "@azure/identity";
import { BlobServiceClient } from "@azure/storage-blob";
import { createWriteStream } from "node:fs";
import { mkdir, rm } from "node:fs/promises";
import path from "node:path";
import { pipeline } from "node:stream/promises";

const required = (name) => {
  const value = process.env[name];
  if (!value) throw new Error(`${name} is required`);
  return value;
};

const account = required("AZURE_STORAGE_ACCOUNT_NAME");
const containerName = required("AZURE_STORAGE_CONTAINER_NAME");
const outputDir = path.resolve(required("BLOB_BACKUP_DIR"));
const service = new BlobServiceClient(
  `https://${account}.blob.core.windows.net`,
  new DefaultAzureCredential()
);
const container = service.getContainerClient(containerName);
await mkdir(outputDir, { recursive: true });
try {
  let count = 0;
  for await (const item of container.listBlobsFlat()) {
    if (!item.name || item.name.includes("..") || path.isAbsolute(item.name)) {
      throw new Error(`Invalid blob name: ${item.name}`);
    }
    const target = path.join(outputDir, item.name);
    await mkdir(path.dirname(target), { recursive: true });
    const response = await container.getBlobClient(item.name).download();
    if (!response.readableStreamBody) {
      throw new Error(`Blob has no stream: ${item.name}`);
    }
    await pipeline(response.readableStreamBody, createWriteStream(target));
    count += 1;
  }
  console.log(JSON.stringify({ container: containerName, blobs: count, outputDir }));
} catch (error) {
  await rm(outputDir, { recursive: true, force: true });
  throw error;
}
