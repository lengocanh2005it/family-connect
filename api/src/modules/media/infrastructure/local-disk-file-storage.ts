import { Injectable } from "@nestjs/common";
import { randomBytes } from "node:crypto";
import { createReadStream } from "node:fs";
import { lstat, mkdir, open, readdir, rm, writeFile } from "node:fs/promises";
import { resolve, join } from "node:path";
import type { Readable } from "node:stream";
import { FileStorage, StoredFile } from "../application/media.ports.js";

// 128 random bits as hex: not guessable, and safe as a file name.
const KEY_PATTERN = /^[0-9a-f]{32}$/;

/**
 * Stores photos on a local volume (docs/srs/06-technical-architecture.md:
 * "local volume, upgrade to S3/MinIO when needed"). The directory comes from
 * MEDIA_STORAGE_DIR and is never served statically; files are only read
 * through GET /v1/media/:id after the membership check.
 */
@Injectable()
export class LocalDiskFileStorage extends FileStorage {
  private readonly root = resolve(
    process.env.MEDIA_STORAGE_DIR ?? "storage/media"
  );

  async save(bytes: Uint8Array): Promise<string> {
    await mkdir(this.root, { recursive: true, mode: 0o700 });
    const key = randomBytes(16).toString("hex");
    // "wx" never overwrites an existing file.
    await writeFile(this.path(key), bytes, { flag: "wx", mode: 0o600 });
    return key;
  }

  async open(key: string): Promise<Readable | null> {
    const path = this.path(key);
    try {
      const handle = await open(path, "r");
      return createReadStream(path, { fd: handle });
    } catch (error) {
      if ((error as NodeJS.ErrnoException).code === "ENOENT") return null;
      throw error;
    }
  }

  async remove(key: string): Promise<void> {
    await rm(this.path(key), { force: true });
  }

  // Only regular files named like a key, directly in the root: never a
  // directory, a symlink or anything else someone put on the volume.
  async list(): Promise<StoredFile[]> {
    let entries;
    try {
      entries = await readdir(this.root, { withFileTypes: true });
    } catch (error) {
      if ((error as NodeJS.ErrnoException).code === "ENOENT") return [];
      throw error;
    }
    const files: StoredFile[] = [];
    for (const entry of entries) {
      if (!entry.isFile() || !KEY_PATTERN.test(entry.name)) continue;
      const info = await lstat(this.path(entry.name));
      files.push({ key: entry.name, modifiedAt: info.mtime });
    }
    return files;
  }

  private path(key: string): string {
    if (!KEY_PATTERN.test(key)) throw new Error("Invalid storage key");
    return join(this.root, key);
  }
}
