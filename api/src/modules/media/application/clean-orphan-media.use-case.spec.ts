import type { Readable } from "node:stream";
import type { Clock } from "../../../shared/clock.js";
import {
  AttachmentAccess,
  AttachmentAccessRegistry,
} from "./attachment-access.js";
import {
  CleanOrphanMediaUseCase,
  ORPHAN_MEDIA_AGE_MS,
} from "./clean-orphan-media.use-case.js";
import {
  FileStorage,
  OrphanMediaStore,
  type StoredFile,
} from "./media.ports.js";

const NOW = new Date("2026-12-10T03:00:00.000Z");
const clock: Clock = { now: () => NOW };
const old = new Date(NOW.getTime() - ORPHAN_MEDIA_AGE_MS - 1);
const recent = new Date(NOW.getTime() - ORPHAN_MEDIA_AGE_MS + 60_000);

class Rows extends OrphanMediaStore {
  rows: Array<{ id: string; storageKey: string; createdAt: Date }> = [];

  async listCreatedBefore(
    cutoff: Date,
    afterId: string | undefined,
    limit: number
  ) {
    return this.rows
      .filter((row) => row.createdAt < cutoff && (!afterId || row.id > afterId))
      .sort((a, b) => (a.id < b.id ? -1 : 1))
      .slice(0, limit);
  }

  async delete(mediaId: string) {
    this.rows = this.rows.filter((row) => row.id !== mediaId);
  }

  async existingStorageKeys(keys: string[]) {
    return new Set(
      this.rows.map((row) => row.storageKey).filter((key) => keys.includes(key))
    );
  }
}

class Disk extends FileStorage {
  files = new Map<string, Date>();
  save(): Promise<string> {
    throw new Error("unused");
  }
  open(): Promise<Readable | null> {
    throw new Error("unused");
  }
  async remove(key: string) {
    this.files.delete(key);
  }
  async list(): Promise<StoredFile[]> {
    return [...this.files].map(([key, modifiedAt]) => ({ key, modifiedAt }));
  }
}

class Chat extends AttachmentAccess {
  constructor(private readonly attached: string[]) {
    super();
  }
  canRead() {
    return Promise.resolve("NOT_ATTACHED" as const);
  }
  attachedAmong(ids: string[]) {
    return Promise.resolve(ids.filter((id) => this.attached.includes(id)));
  }
}

function setup(attached: string[], register = true) {
  const rows = new Rows();
  const disk = new Disk();
  const registry = new AttachmentAccessRegistry();
  if (register) registry.register(new Chat(attached));
  const job = new CleanOrphanMediaUseCase(rows, disk, registry, clock);
  const upload = (id: string, createdAt: Date) => {
    rows.rows.push({ id, storageKey: `key-${id}`, createdAt });
    disk.files.set(`key-${id}`, createdAt);
  };
  return { rows, disk, job, upload };
}

describe("CleanOrphanMediaUseCase", () => {
  it("deletes the row and file of a photo nobody attached within the grace period", async () => {
    const { rows, disk, job, upload } = setup(["a"]);
    upload("a", old); // attached
    upload("b", old); // orphan
    upload("c", recent); // still within the grace period

    expect(await job.execute()).toEqual({ unattached: 1, strayFiles: 0 });
    expect(rows.rows.map((row) => row.id)).toEqual(["a", "c"]);
    expect([...disk.files.keys()]).toEqual(["key-a", "key-c"]);
  });

  it("deletes old files that no media row points at, and nothing newer", async () => {
    const { disk, job } = setup([]);
    disk.files.set("stray-old", old);
    disk.files.set("stray-new", recent);

    expect(await job.execute()).toEqual({ unattached: 0, strayFiles: 1 });
    expect([...disk.files.keys()]).toEqual(["stray-new"]);
  });

  it("pages through more photos than one batch", async () => {
    const { rows, job, upload } = setup([]);
    for (let i = 0; i < 250; i += 1) upload(String(i).padStart(3, "0"), old);

    expect((await job.execute()).unattached).toBe(250);
    expect(rows.rows).toEqual([]);
  });

  it("is idempotent and only counts in a dry run", async () => {
    const { rows, disk, job, upload } = setup([]);
    upload("b", old);
    disk.files.set("stray", old);

    expect(await job.execute({ dryRun: true })).toEqual({
      unattached: 1,
      strayFiles: 1,
    });
    expect(rows.rows).toHaveLength(1);
    expect(disk.files.size).toBe(2);

    await job.execute();
    expect(await job.execute()).toEqual({ unattached: 0, strayFiles: 0 });
  });

  it("does nothing while no attaching module is registered", async () => {
    const { rows, job, upload } = setup([], false);
    upload("b", old);

    expect(await job.execute()).toEqual({ unattached: 0, strayFiles: 0 });
    expect(rows.rows).toHaveLength(1);
  });
});
