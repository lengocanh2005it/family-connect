import { FakeClock, FakeMediaRepository } from "../application/fakes.js";
import type { MediaObjectRecord } from "../domain/media-object.js";
import { OrphanMediaCleanupWorker } from "./orphan-media-cleanup.worker.js";

const NOW = new Date("2026-12-10T12:00:00.000Z");
const HOUR = 60 * 60_000;

function record(overrides: Partial<MediaObjectRecord> = {}): MediaObjectRecord {
  return {
    id: overrides.id ?? "media-1",
    familyId: overrides.familyId ?? "family-1",
    uploaderId: overrides.uploaderId ?? "owner-1",
    storagePath: overrides.storagePath ?? "media-1.jpg",
    mimeType: overrides.mimeType ?? "image/jpeg",
    sizeBytes: overrides.sizeBytes ?? 1024,
    createdAt: overrides.createdAt ?? new Date(NOW.getTime() - 25 * HOUR),
  };
}

function setup() {
  const repo = new FakeMediaRepository();
  const worker = new OrphanMediaCleanupWorker(repo, new FakeClock(NOW));
  return { repo, worker };
}

it("deletes only media older than 24 hours with no Moment or chat reference", async () => {
  const { repo, worker } = setup();
  repo.records.set(
    "orphan",
    record({ id: "orphan", storagePath: "orphan.jpg" })
  );
  repo.records.set(
    "boundary",
    record({
      id: "boundary",
      storagePath: "boundary.jpg",
      createdAt: new Date(NOW.getTime() - 24 * HOUR),
    })
  );
  repo.records.set(
    "young",
    record({
      id: "young",
      storagePath: "young.jpg",
      createdAt: new Date(NOW.getTime() - HOUR),
    })
  );
  repo.records.set(
    "attached",
    record({ id: "attached", storagePath: "attached.jpg" })
  );
  repo.records.set("chat", record({ id: "chat", storagePath: "chat.jpg" }));
  repo.attachedMediaIds.add("attached");
  repo.chatAttachmentPaths.add("chat.jpg");

  await worker.processDue();

  expect([...repo.records.keys()].sort()).toEqual([
    "attached",
    "boundary",
    "chat",
    "young",
  ]);
  expect(repo.cleanupTasks).toEqual([
    {
      dedupKey: "media:orphan:orphan",
      kind: "MEDIA_DELETE",
      familyId: "family-1",
      storagePath: "orphan.jpg",
    },
  ]);
});

it("re-checks eligibility at deletion time so a newly attached candidate survives", async () => {
  const { repo, worker } = setup();
  const candidate = record();
  repo.records.set(candidate.id, candidate);

  const originalFind = repo.findOrphansCreatedBefore.bind(repo);
  repo.findOrphansCreatedBefore = async (createdBefore, limit) => {
    const found = await originalFind(createdBefore, limit);
    repo.attachedMediaIds.add(candidate.id);
    return found;
  };

  await worker.processDue();

  expect(repo.records.has(candidate.id)).toBe(true);
  expect(repo.cleanupTasks).toEqual([]);
});

it("honors the batch limit and does not enqueue duplicate tasks on repeated runs", async () => {
  const { repo, worker } = setup();
  repo.records.set("first", record({ id: "first", storagePath: "first.jpg" }));
  repo.records.set(
    "second",
    record({ id: "second", storagePath: "second.jpg" })
  );

  await worker.processDue(1);
  expect(repo.records.size).toBe(1);
  expect(repo.cleanupTasks).toHaveLength(1);

  await worker.processDue(10);
  await worker.processDue(10);

  expect(repo.records.size).toBe(0);
  expect(repo.cleanupTasks.map((task) => task.dedupKey).sort()).toEqual([
    "media:orphan:first",
    "media:orphan:second",
  ]);
});

it("does not start the timer when ORPHAN_MEDIA_CLEANUP_WORKER=off", () => {
  const previous = process.env.ORPHAN_MEDIA_CLEANUP_WORKER;
  process.env.ORPHAN_MEDIA_CLEANUP_WORKER = "off";
  try {
    const { worker } = setup();
    worker.onModuleInit();
    expect((worker as never as { timer?: unknown }).timer).toBeUndefined();
  } finally {
    if (previous === undefined) delete process.env.ORPHAN_MEDIA_CLEANUP_WORKER;
    else process.env.ORPHAN_MEDIA_CLEANUP_WORKER = previous;
  }
});

it("starts the timer when ORPHAN_MEDIA_CLEANUP_WORKER is not off", () => {
  const previous = process.env.ORPHAN_MEDIA_CLEANUP_WORKER;
  delete process.env.ORPHAN_MEDIA_CLEANUP_WORKER;
  const { worker } = setup();
  try {
    worker.onModuleInit();
    expect(
      (worker as never as { timer?: ReturnType<typeof setInterval> }).timer
    ).toBeDefined();
  } finally {
    worker.onModuleDestroy();
    if (previous === undefined) delete process.env.ORPHAN_MEDIA_CLEANUP_WORKER;
    else process.env.ORPHAN_MEDIA_CLEANUP_WORKER = previous;
  }
});
