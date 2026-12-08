import { jest } from "@jest/globals";
import { Readable } from "node:stream";
import {
  AzureBlobMediaStorage,
  type AzureBlobContainerClient,
} from "./azure-blob-media-storage.js";

class FakeBlobClient {
  readonly uploads: Array<{
    data: Buffer;
    contentType?: string;
  }> = [];
  deleted = false;
  downloadBody: NodeJS.ReadableStream | null = Readable.from([
    Buffer.from("blob-data"),
  ]);

  async uploadData(
    data: Buffer,
    options?: { blobHTTPHeaders?: { blobContentType?: string } }
  ): Promise<void> {
    this.uploads.push({
      data,
      contentType: options?.blobHTTPHeaders?.blobContentType,
    });
  }

  async download(): Promise<{
    readableStreamBody: NodeJS.ReadableStream | null;
  }> {
    return { readableStreamBody: this.downloadBody };
  }

  async deleteIfExists(): Promise<void> {
    this.deleted = true;
  }
}

class FakeContainerClient implements AzureBlobContainerClient {
  readonly blobs = new Map<string, FakeBlobClient>();

  getBlockBlobClient(blobName: string): FakeBlobClient {
    const blob = this.blobs.get(blobName) ?? new FakeBlobClient();
    this.blobs.set(blobName, blob);
    return blob;
  }
}

describe("AzureBlobMediaStorage", () => {
  it("propagates storage failures for upload, download, and delete", async () => {
    const container = new FakeContainerClient();
    const blob = container.getBlockBlobClient("photo.jpg");
    jest.spyOn(container, "getBlockBlobClient").mockReturnValue(blob);
    const failure = new Error("Storage unavailable");
    jest.spyOn(blob, "uploadData").mockRejectedValue(failure);
    jest.spyOn(blob, "download").mockRejectedValue(failure);
    jest.spyOn(blob, "deleteIfExists").mockRejectedValue(failure);
    const storage = new AzureBlobMediaStorage(container);

    await expect(storage.save(Buffer.from("image"), "jpg")).rejects.toBe(
      failure
    );
    await expect(storage.openReadStream("photo.jpg")).rejects.toBe(failure);
    await expect(storage.delete("photo.jpg")).rejects.toBe(failure);
  });

  it("rejects a download without a body", async () => {
    const container = new FakeContainerClient();
    container.getBlockBlobClient("photo.jpg").downloadBody = null;
    const storage = new AzureBlobMediaStorage(container);

    await expect(storage.openReadStream("photo.jpg")).rejects.toThrow(
      "Blob download did not return a readable stream"
    );
  });

  it("uploads with the image content type and streams a blob", async () => {
    const container = new FakeContainerClient();
    const storage = new AzureBlobMediaStorage(container);

    const path = await storage.save(Buffer.from("image"), "jpg");
    const blob = container.blobs.get(path);
    expect(blob?.uploads[0]).toEqual({
      data: Buffer.from("image"),
      contentType: "image/jpeg",
    });

    const stream = await storage.openReadStream(path);
    const chunks: Buffer[] = [];
    for await (const chunk of stream) {
      chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
    }
    expect(Buffer.concat(chunks)).toEqual(Buffer.from("blob-data"));
  });

  it("deletes blobs and rejects unsafe paths", async () => {
    const container = new FakeContainerClient();
    const storage = new AzureBlobMediaStorage(container);

    await storage.delete("photo.jpg");
    expect(container.blobs.get("photo.jpg")?.deleted).toBe(true);
    await expect(storage.delete("../outside.jpg")).rejects.toThrow();
    await expect(storage.openReadStream("/etc/passwd")).rejects.toThrow();
  });
});
