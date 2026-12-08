import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { LocalVolumeMediaStorage } from "./local-volume-media-storage.js";

describe("LocalVolumeMediaStorage", () => {
  let tempDir: string;
  let storage: LocalVolumeMediaStorage;

  beforeEach(async () => {
    tempDir = await mkdtemp(path.join(tmpdir(), "fc-media-test-"));
    storage = new LocalVolumeMediaStorage(tempDir);
  });

  afterEach(async () => {
    await rm(tempDir, { recursive: true, force: true });
  });

  it("saves buffers under random filenames and streams them back", async () => {
    const payload = Buffer.from("clean-jpeg-payload");
    const path1 = await storage.save(payload, "jpg");
    const path2 = await storage.save(payload, "jpg");

    expect(path1).toMatch(/^[0-9a-f-]+\.jpg$/);
    expect(path2).toMatch(/^[0-9a-f-]+\.jpg$/);
    expect(path1).not.toBe(path2);

    const stream = await storage.openReadStream(path1);
    const chunks: Buffer[] = [];
    for await (const chunk of stream) {
      chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
    }
    expect(Buffer.concat(chunks)).toEqual(payload);
  });

  it("prevents path traversal when opening or deleting files", async () => {
    await expect(storage.openReadStream("../etc/passwd")).rejects.toThrow();
    await expect(storage.openReadStream("/etc/passwd")).rejects.toThrow();
    await expect(storage.delete("../outside.jpg")).rejects.toThrow();
  });
});
