import type { Readable } from "node:stream";
import { MediaStoragePort } from "../../moments/application/media-storage.port.js";
import { RealtimeEvictionPort } from "../../realtime/application/realtime-eviction.port.js";
import type {
  CleanupTaskRecord,
  FamilyLifecycleRepository,
} from "../application/family-lifecycle.repository.js";
import {
  cleanupBackoffMs,
  FamilyCleanupWorker,
} from "./family-cleanup.worker.js";

const now = new Date("2026-12-09T00:00:00Z");

function setup(failPaths: string[] = []) {
  const completed: string[] = [];
  const rescheduled: Array<{ attempts: number; next: Date; error: string }> =
    [];
  const deleted: string[] = [];
  const evicted: Array<[string, string]> = [];

  const tasks: CleanupTaskRecord[] = [
    {
      id: "t-media",
      dedupKey: "media:x",
      kind: "MEDIA_DELETE",
      familyId: "family",
      userId: null,
      storagePath: "a.jpg",
      attempts: 0,
    },
    {
      id: "t-evict",
      dedupKey: "realtime:x",
      kind: "REALTIME_EVICT",
      familyId: "family",
      userId: "member",
      storagePath: null,
      attempts: 2,
    },
  ];
  const repo = {
    async findDueCleanupTasks() {
      return tasks;
    },
    async completeCleanupTask(id: string) {
      completed.push(id);
    },
    async rescheduleCleanupTask(
      _id: string,
      attempts: number,
      next: Date,
      error: string
    ) {
      rescheduled.push({ attempts, next, error });
    },
  } as unknown as FamilyLifecycleRepository;

  const media = new (class extends MediaStoragePort {
    async save(): Promise<string> {
      throw new Error("unused");
    }
    async openReadStream(): Promise<Readable> {
      throw new Error("unused");
    }
    async delete(path: string) {
      if (failPaths.includes(path)) throw new Error("storage down");
      deleted.push(path);
    }
  })();
  const eviction = new (class extends RealtimeEvictionPort {
    async evictFromFamily(userId: string, familyId: string) {
      evicted.push([userId, familyId]);
    }
  })();

  const worker = new FamilyCleanupWorker(repo, media, eviction, {
    now: () => now,
  } as never);
  return { worker, completed, rescheduled, deleted, evicted };
}

it("processes media deletion and realtime eviction idempotently", async () => {
  const { worker, completed, deleted, evicted } = setup();
  await expect(worker.processDue()).resolves.toBe(2);
  expect(deleted).toEqual(["a.jpg"]);
  expect(evicted).toEqual([["member", "family"]]);
  expect(completed).toEqual(["t-media", "t-evict"]);
});

it("reschedules a failed task with bounded backoff instead of throwing", async () => {
  const { worker, completed, rescheduled } = setup(["a.jpg"]);
  await expect(worker.processDue()).resolves.toBe(1);
  expect(completed).toEqual(["t-evict"]);
  expect(rescheduled).toEqual([
    {
      attempts: 1,
      next: new Date(now.getTime() + 1000),
      error: "storage down",
    },
  ]);
});

it("caps exponential backoff", () => {
  expect(cleanupBackoffMs(1)).toBe(1000);
  expect(cleanupBackoffMs(3)).toBe(4000);
  expect(cleanupBackoffMs(100)).toBe(5 * 60_000);
});
