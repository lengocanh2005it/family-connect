import {
  mkdir,
  mkdtemp,
  readdir,
  rm,
  stat,
  symlink,
  writeFile,
} from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { Readable } from "node:stream";
import { LocalDiskFileStorage } from "./local-disk-file-storage.js";

async function readAll(stream: Readable): Promise<Buffer> {
  const chunks: Buffer[] = [];
  for await (const chunk of stream) chunks.push(Buffer.from(chunk));
  return Buffer.concat(chunks);
}

describe("LocalDiskFileStorage", () => {
  const previous = process.env.MEDIA_STORAGE_DIR;
  let dir: string;
  let storage: LocalDiskFileStorage;

  beforeEach(async () => {
    dir = await mkdtemp(join(tmpdir(), "fc-media-"));
    process.env.MEDIA_STORAGE_DIR = dir;
    storage = new LocalDiskFileStorage();
  });

  afterEach(async () => {
    await rm(dir, { recursive: true, force: true });
    if (previous === undefined) delete process.env.MEDIA_STORAGE_DIR;
    else process.env.MEDIA_STORAGE_DIR = previous;
  });

  it("saves under a random 128-bit key, readable only by the server user", async () => {
    const a = await storage.save(Uint8Array.from([1, 2, 3]));
    const b = await storage.save(Uint8Array.from([1, 2, 3]));

    expect(a).toMatch(/^[0-9a-f]{32}$/);
    expect(b).not.toBe(a);
    expect((await readdir(dir)).sort()).toEqual([a, b].sort());
    expect((await stat(join(dir, a))).mode & 0o777).toBe(0o600);
    expect(await readAll((await storage.open(a))!)).toEqual(
      Buffer.from([1, 2, 3])
    );
  });

  it("returns null for a removed file", async () => {
    const key = await storage.save(Uint8Array.from([7]));
    await storage.remove(key);

    expect(await storage.open(key)).toBeNull();
  });

  it("refuses keys that could escape the storage directory", async () => {
    await expect(storage.open("../../etc/passwd")).rejects.toThrow(
      "Invalid storage key"
    );
    await expect(storage.remove("../x")).rejects.toThrow("Invalid storage key");
  });

  it("lists only regular files named like a key, so cleanup never leaves the directory", async () => {
    const key = await storage.save(Uint8Array.from([1]));
    const outside = await mkdtemp(join(tmpdir(), "fc-outside-"));
    const target = join(outside, "keep.jpg");
    await writeFile(target, "keep");
    await symlink(target, join(dir, "0".repeat(32)));
    await mkdir(join(dir, "f".repeat(32)));
    await writeFile(join(dir, "notes.txt"), "not a key");

    const files = await storage.list();

    expect(files.map((file) => file.key)).toEqual([key]);
    expect(files[0]!.modifiedAt.getTime()).toBeGreaterThan(0);
    await storage.remove(key);
    expect(await stat(target)).toBeDefined();
    await rm(outside, { recursive: true, force: true });
  });

  it("lists nothing before the first upload created the directory", async () => {
    await rm(dir, { recursive: true, force: true });

    expect(await storage.list()).toEqual([]);
  });
});
