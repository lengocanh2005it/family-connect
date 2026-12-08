import { Injectable, Optional } from "@nestjs/common";
import { randomBytes, randomUUID } from "node:crypto";
import { createReadStream } from "node:fs";
import { mkdir, unlink, writeFile } from "node:fs/promises";
import path from "node:path";
import type { Readable } from "node:stream";
import { MediaStoragePort } from "../application/media-storage.port.js";

const DEFAULT_MEDIA_STORAGE_DIR = path.resolve(process.cwd(), "var/media");

@Injectable()
export class LocalVolumeMediaStorage extends MediaStoragePort {
  private readonly rootDir: string;

  constructor(@Optional() rootDir?: string) {
    super();
    const configured = rootDir ?? process.env.MEDIA_STORAGE_DIR;
    this.rootDir = path.resolve(configured || DEFAULT_MEDIA_STORAGE_DIR);
  }

  async save(buffer: Buffer, extension: string): Promise<string> {
    if (!/^[a-z0-9]+$/i.test(extension)) {
      throw new Error("Invalid file extension");
    }
    await mkdir(this.rootDir, { recursive: true });

    const filename = `${randomUUID()}-${randomBytes(8).toString("hex")}.${extension.toLowerCase()}`;
    const targetPath = this.resolveSafePath(filename);
    await writeFile(targetPath, buffer);
    return filename;
  }

  async openReadStream(storagePath: string): Promise<Readable> {
    const targetPath = this.resolveSafePath(storagePath);
    return createReadStream(targetPath);
  }

  async delete(storagePath: string): Promise<void> {
    const targetPath = this.resolveSafePath(storagePath);
    try {
      await unlink(targetPath);
    } catch (error) {
      if (
        error &&
        typeof error === "object" &&
        "code" in error &&
        (error as { code?: string }).code === "ENOENT"
      ) {
        return;
      }
      throw error;
    }
  }

  private resolveSafePath(relativePath: string): string {
    if (!relativePath || path.isAbsolute(relativePath)) {
      throw new Error("Invalid storage path");
    }
    const resolved = path.resolve(this.rootDir, relativePath);
    if (!resolved.startsWith(`${this.rootDir}${path.sep}`)) {
      throw new Error("Path traversal detected");
    }
    return resolved;
  }
}
