import { DefaultAzureCredential } from "@azure/identity";
import { BlobServiceClient } from "@azure/storage-blob";
import { randomBytes, randomUUID } from "node:crypto";
import type { Readable } from "node:stream";
import { requireEnv } from "../../../infrastructure/config/require-env.js";
import { MediaStoragePort } from "../application/media-storage.port.js";

interface AzureBlobClient {
  uploadData(
    data: Buffer,
    options?: {
      blobHTTPHeaders?: { blobContentType?: string };
    }
  ): Promise<unknown>;
  download(): Promise<{
    readableStreamBody?: NodeJS.ReadableStream | null;
  }>;
  deleteIfExists(): Promise<unknown>;
}

export interface AzureBlobContainerClient {
  getBlockBlobClient(blobName: string): AzureBlobClient;
}

export function createAzureBlobContainerClient(): AzureBlobContainerClient {
  const accountName = requireEnv("AZURE_STORAGE_ACCOUNT_NAME");
  const containerName = requireEnv("AZURE_STORAGE_CONTAINER_NAME");
  const serviceClient = new BlobServiceClient(
    `https://${accountName}.blob.core.windows.net`,
    new DefaultAzureCredential()
  );

  return serviceClient.getContainerClient(containerName);
}

export class AzureBlobMediaStorage extends MediaStoragePort {
  constructor(private readonly containerClient: AzureBlobContainerClient) {
    super();
  }

  async save(buffer: Buffer, extension: string): Promise<string> {
    if (!/^[a-z0-9]+$/i.test(extension)) {
      throw new Error("Invalid file extension");
    }

    const blobName = `${randomUUID()}-${randomBytes(8).toString("hex")}.${extension.toLowerCase()}`;
    await this.containerClient.getBlockBlobClient(blobName).uploadData(buffer, {
      blobHTTPHeaders: { blobContentType: contentTypeForExtension(extension) },
    });
    return blobName;
  }

  async openReadStream(storagePath: string): Promise<Readable> {
    const blob = this.containerClient.getBlockBlobClient(
      this.validateStoragePath(storagePath)
    );
    const response = await blob.download();
    if (!response.readableStreamBody) {
      throw new Error("Blob download did not return a readable stream");
    }
    return response.readableStreamBody as Readable;
  }

  async delete(storagePath: string): Promise<void> {
    await this.containerClient
      .getBlockBlobClient(this.validateStoragePath(storagePath))
      .deleteIfExists();
  }

  private validateStoragePath(storagePath: string): string {
    if (
      !storagePath ||
      storagePath.startsWith("/") ||
      storagePath.includes("\\") ||
      storagePath.split("/").includes("..")
    ) {
      throw new Error("Invalid storage path");
    }
    return storagePath;
  }
}

function contentTypeForExtension(extension: string): string {
  switch (extension.toLowerCase()) {
    case "jpg":
    case "jpeg":
      return "image/jpeg";
    case "png":
      return "image/png";
    case "webp":
      return "image/webp";
    default:
      return "application/octet-stream";
  }
}
