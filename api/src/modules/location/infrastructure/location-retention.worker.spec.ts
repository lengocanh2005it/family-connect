import {
  FakeClock,
  FakeLocationShareRepository,
} from "../application/fakes.js";
import { StartShareUseCase } from "../application/start-share.use-case.js";
import { LocationRetentionWorker } from "./location-retention.worker.js";
import {
  buildFakeAccessPolicy,
  FakeTransactionRunner,
} from "../application/fakes.js";

const NOW = new Date("2026-12-10T12:00:00.000Z");
const HOUR = 60 * 60_000;

function ago(ms: number): Date {
  return new Date(NOW.getTime() - ms);
}

function setup() {
  const shares = new FakeLocationShareRepository();
  const clock = new FakeClock(NOW);
  const worker = new LocationRetentionWorker(shares, clock);
  return { shares, clock, worker };
}

function seedShare(
  shares: FakeLocationShareRepository,
  overrides: Partial<{
    id: string;
    state: string;
    expiresAt: Date;
    revokedAt: Date | null;
    commandId: string;
  }> = {}
): void {
  const id = overrides.id ?? "share-1";
  shares._seed({
    id,
    familyId: "family-1",
    ownerUserId: "owner-1",
    state: overrides.state ?? "ACTIVE",
    visibilityMode: "FAMILY",
    commandId: overrides.commandId ?? `cmd-${id}`,
    startedAt: ago(2 * HOUR),
    expiresAt: overrides.expiresAt ?? ago(HOUR),
    revokedAt: overrides.revokedAt ?? null,
    recipients: [],
    lastSeq: 3,
  });
}

function seedSample(
  shares: FakeLocationShareRepository,
  overrides: Partial<{
    id: string;
    shareId: string;
    clientSampleId: string;
    seq: number;
    capturedAt: Date;
    receivedAt: Date;
  }> = {}
): void {
  shares._seedSample({
    id: overrides.id ?? "sample-1",
    shareId: overrides.shareId ?? "share-1",
    clientSampleId: overrides.clientSampleId ?? "sample-1",
    seq: overrides.seq ?? 1,
    lat: 10.7769,
    lon: 106.7009,
    accuracyM: 12,
    capturedAt: overrides.capturedAt ?? ago(HOUR),
    receivedAt: overrides.receivedAt ?? ago(HOUR),
    batteryPct: null,
  });
}

it("materializes expiry and retains the tombstone commandId", async () => {
  const { shares, worker } = setup();
  seedShare(shares);

  await worker.processDue();

  const retained = await shares.findByCommandId("cmd-share-1");
  expect(retained).toMatchObject({
    id: "share-1",
    state: "EXPIRED",
    commandId: "cmd-share-1",
  });
});

it("deletes samples older than 24h in every share state and retains the exact 24h boundary", async () => {
  const { shares, worker } = setup();
  seedShare(shares, {
    id: "active",
    expiresAt: new Date(NOW.getTime() + HOUR),
  });
  seedShare(shares, {
    id: "stopped",
    state: "STOPPED",
    revokedAt: ago(2 * HOUR),
    expiresAt: new Date(NOW.getTime() + HOUR),
  });
  seedShare(shares, { id: "expired", state: "EXPIRED", expiresAt: ago(HOUR) });

  seedSample(shares, {
    id: "old-active",
    shareId: "active",
    receivedAt: ago(24 * HOUR + 1),
    capturedAt: ago(HOUR),
  });
  seedSample(shares, {
    id: "old-stopped",
    shareId: "stopped",
    receivedAt: ago(25 * HOUR),
    capturedAt: ago(HOUR),
  });
  seedSample(shares, {
    id: "old-expired",
    shareId: "expired",
    receivedAt: ago(26 * HOUR),
    capturedAt: ago(HOUR),
  });
  seedSample(shares, {
    id: "boundary-active",
    shareId: "active",
    receivedAt: ago(24 * HOUR),
    capturedAt: ago(48 * HOUR),
  });
  seedSample(shares, {
    id: "boundary-stopped",
    shareId: "stopped",
    receivedAt: ago(24 * HOUR),
    capturedAt: ago(48 * HOUR),
  });
  seedSample(shares, {
    id: "fresh-expired",
    shareId: "expired",
    receivedAt: ago(23 * HOUR),
    capturedAt: ago(72 * HOUR),
  });

  await worker.processDue();

  expect(shares._sampleIds()).toEqual([
    "boundary-active",
    "boundary-stopped",
    "fresh-expired",
  ]);
});

it("does not expire a future share and is idempotent on repeated runs", async () => {
  const { shares, worker } = setup();
  seedShare(shares, { expiresAt: new Date(NOW.getTime() + HOUR) });
  seedSample(shares, { receivedAt: ago(HOUR) });

  await worker.processDue();
  await worker.processDue();

  expect(await shares.findById("share-1")).toMatchObject({ state: "ACTIVE" });
  expect(shares._sampleIds()).toEqual(["sample-1"]);
});

it("keeps the tombstone resolvable by commandId without creating a new share", async () => {
  const { shares, clock, worker } = setup();
  const access = buildFakeAccessPolicy();
  access.familyRepo.addMember("family-1", "owner-1");
  const startShare = new StartShareUseCase(
    clock,
    { next: () => "unused-id" } as never,
    access.familyAccess,
    shares,
    new FakeTransactionRunner()
  );
  seedShare(shares);

  await worker.processDue();
  const retried = await startShare.execute({
    callerId: "owner-1",
    familyId: "family-1",
    expiresAt: new Date(NOW.getTime() + HOUR).toISOString(),
    commandId: "cmd-share-1",
  });

  expect(retried).toMatchObject({ id: "share-1", state: "EXPIRED" });
  expect(await shares.findById("unused-id")).toBeNull();
});

it("honors the batch limit for expiry and sample deletion", async () => {
  const { shares, worker } = setup();
  seedShare(shares, { id: "share-1" });
  seedShare(shares, { id: "share-2" });
  seedSample(shares, {
    id: "old-1",
    shareId: "share-1",
    clientSampleId: "old-1",
    receivedAt: ago(25 * HOUR),
  });
  seedSample(shares, {
    id: "old-2",
    shareId: "share-2",
    clientSampleId: "old-2",
    receivedAt: ago(25 * HOUR),
  });

  await worker.processDue(1);

  const remainingShares = [
    await shares.findById("share-1"),
    await shares.findById("share-2"),
  ];
  expect(
    remainingShares.filter((share) => share?.state === "EXPIRED")
  ).toHaveLength(1);
  expect(shares._sampleIds()).toHaveLength(1);
});

it("does not start the timer when LOCATION_RETENTION_WORKER=off", () => {
  const previous = process.env.LOCATION_RETENTION_WORKER;
  process.env.LOCATION_RETENTION_WORKER = "off";
  try {
    const { worker } = setup();
    worker.onModuleInit();
    expect((worker as never as { timer?: unknown }).timer).toBeUndefined();
  } finally {
    if (previous === undefined) delete process.env.LOCATION_RETENTION_WORKER;
    else process.env.LOCATION_RETENTION_WORKER = previous;
  }
});

it("starts the timer when LOCATION_RETENTION_WORKER is not off", () => {
  const previous = process.env.LOCATION_RETENTION_WORKER;
  delete process.env.LOCATION_RETENTION_WORKER;
  const { worker } = setup();
  try {
    worker.onModuleInit();
    expect(
      (worker as never as { timer?: ReturnType<typeof setInterval> }).timer
    ).toBeDefined();
  } finally {
    worker.onModuleDestroy();
    if (previous === undefined) delete process.env.LOCATION_RETENTION_WORKER;
    else process.env.LOCATION_RETENTION_WORKER = previous;
  }
});
