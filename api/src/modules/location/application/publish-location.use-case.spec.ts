/**
 * Unit tests for PublishLocationUseCase (W1-T7)
 *
 * Seams under test: PublishLocationUseCase.execute(PublishLocationCommand)
 *
 * Test cases:
 *   ✓ Accept valid location sample → store with server received_at
 *   ✓ Reject share that does not exist → NotFoundError (404)
 *   ✓ Reject share owned by another user → NotFoundError (404)
 *   ✓ Reject revoked share → GoneError (410)
 *   ✓ Reject expired share → GoneError (410)
 *   ✓ Dedup: same client_sample_id → returns existing sample (idempotent, no new write)
 *   ✓ Stale seq ≤ lastSeq → silently discards (returns null)
 *   ✓ Seq equal to lastSeq → also discarded (strict monotonicity)
 *   ✓ capturedAt too far in the future → ValidationError
 *   ✓ capturedAt exactly at now / exactly +5 min accepted; +5 min + 1 ms rejected
 *   ✓ capturedAt far in the past accepted; received_at still the server clock
 *   ✓ Stale sample arriving after a fresh one keeps the newest sample visible
 *   ✓ Accepted sample uses server clock for received_at (not client time)
 *   ✓ batteryPct is forwarded to the sample record
 */

import {
  NotFoundError,
  GoneError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { PublishLocationUseCase } from "./publish-location.use-case.js";
import {
  buildFakeAccessPolicy,
  FakeClock,
  FakeIdGenerator,
  FakeLocationShareRepository,
} from "./fakes.js";
import type { ShareRecord } from "./location-share.repository.js";

// ── Fixtures ──────────────────────────────────────────────────────────────

const NOW = new Date("2026-11-27T10:00:00.000Z");
const FAMILY_ID = "fam-001";
const CALLER_ID = "user-001";
const SHARE_ID = "share-001";
const OTHER_USER = "user-999";

/** Build a base active share record seeded in the fake repo. */
function buildActiveShare(overrides: Partial<ShareRecord> = {}): ShareRecord {
  return {
    id: SHARE_ID,
    familyId: FAMILY_ID,
    ownerUserId: CALLER_ID,
    state: "ACTIVE",
    visibilityMode: "FAMILY",
    commandId: "cmd-001",
    startedAt: new Date(NOW.getTime() - 60_000),
    expiresAt: new Date(NOW.getTime() + 30 * 60_000), // 30 min from now
    revokedAt: null,
    recipients: [],
    lastSeq: -1,
    ...overrides,
  };
}

function buildUseCase(
  shareRepo: FakeLocationShareRepository,
  clock: FakeClock
): PublishLocationUseCase {
  const { familyRepo, familyAccess } = buildFakeAccessPolicy();
  familyRepo.addMember(FAMILY_ID, CALLER_ID);
  return new PublishLocationUseCase(
    clock,
    new FakeIdGenerator(),
    shareRepo,
    familyAccess
  );
}

function capturedAtIso(offsetMs: number = -5000): string {
  return new Date(NOW.getTime() + offsetMs).toISOString();
}

// ── Tests ─────────────────────────────────────────────────────────────────

describe("PublishLocationUseCase", () => {
  let clock: FakeClock;
  let shareRepo: FakeLocationShareRepository;
  let useCase: PublishLocationUseCase;

  beforeEach(() => {
    clock = new FakeClock(NOW);
    shareRepo = new FakeLocationShareRepository();
    useCase = buildUseCase(shareRepo, clock);
  });

  // ── Happy path ────────────────────────────────────────────────────────

  it("accepts a valid sample and stores it with server received_at", async () => {
    shareRepo._seed(buildActiveShare());

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-001",
      seq: 1,
      lat: 10.762622,
      lon: 106.660172,
      accuracyM: 15,
      capturedAt: capturedAtIso(-5000),
    });

    expect(result).not.toBeNull();
    expect(result!.lat).toBe(10.762622);
    expect(result!.lon).toBe(106.660172);
    // received_at MUST equal the server clock, not anything derived from client
    expect(result!.receivedAt.getTime()).toBe(NOW.getTime());
    expect(result!.clientSampleId).toBe("sample-001");
    expect(result!.seq).toBe(1);
  });

  it("forwards batteryPct to the stored sample", async () => {
    shareRepo._seed(buildActiveShare());

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-bat",
      seq: 1,
      lat: 10.0,
      lon: 106.0,
      accuracyM: 20,
      capturedAt: capturedAtIso(),
      batteryPct: 72,
    });

    expect(result?.batteryPct).toBe(72);
  });

  // ── Authorization ─────────────────────────────────────────────────────

  it("throws NotFoundError when share does not exist", async () => {
    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: "nonexistent",
        clientSampleId: "s",
        seq: 1,
        lat: 0,
        lon: 0,
        accuracyM: 10,
        capturedAt: capturedAtIso(),
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws NotFoundError when share belongs to another user (outsider)", async () => {
    shareRepo._seed(buildActiveShare({ ownerUserId: OTHER_USER }));

    await expect(
      useCase.execute({
        callerId: CALLER_ID, // not the owner
        shareId: SHARE_ID,
        clientSampleId: "s",
        seq: 1,
        lat: 0,
        lon: 0,
        accuracyM: 10,
        capturedAt: capturedAtIso(),
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  // ── Session state ─────────────────────────────────────────────────────

  it("throws GoneError for a revoked share", async () => {
    shareRepo._seed(
      buildActiveShare({ revokedAt: new Date(NOW.getTime() - 60_000) })
    );

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s",
        seq: 1,
        lat: 0,
        lon: 0,
        accuracyM: 10,
        capturedAt: capturedAtIso(),
      })
    ).rejects.toBeInstanceOf(GoneError);
  });

  it.each([-1, 0, 1])(
    "T15: gates publication at expiry %+i ms",
    async (offset) => {
      shareRepo._seed(buildActiveShare({ expiresAt: NOW }));
      clock.advance(offset);

      const result = useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s",
        seq: 1,
        lat: 0,
        lon: 0,
        accuracyM: 10,
        capturedAt: capturedAtIso(),
      });

      if (offset < 0) {
        await expect(result).resolves.toMatchObject({
          receivedAt: clock.now(),
        });
      } else {
        await expect(result).rejects.toThrow("Share has expired");
      }
    }
  );

  // ── Dedup: client_sample_id ───────────────────────────────────────────

  it("returns the existing sample idempotently when client_sample_id is repeated", async () => {
    shareRepo._seed(buildActiveShare());

    // First call
    const first = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-dedup",
      seq: 1,
      lat: 10.0,
      lon: 106.0,
      accuracyM: 15,
      capturedAt: capturedAtIso(),
    });

    // Second call – same clientSampleId
    const second = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-dedup",
      seq: 1,
      lat: 20.0, // valid but different coords, should be ignored
      lon: 105.0,
      accuracyM: 999,
      capturedAt: capturedAtIso(),
    });

    // Should have returned the same record (no new write)
    expect(second).not.toBeNull();
    expect(second!.id).toBe(first!.id);
    expect(second!.lat).toBe(10.0);
    expect(second!.lon).toBe(106.0);
  });

  // ── Seq monotonicity ──────────────────────────────────────────────────

  it("discards a sample with seq strictly lower than lastSeq (stale write)", async () => {
    shareRepo._seed(buildActiveShare({ lastSeq: 5 }));

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-stale",
      seq: 3, // older than lastSeq = 5
      lat: 10.0,
      lon: 106.0,
      accuracyM: 10,
      capturedAt: capturedAtIso(),
    });

    expect(result).toBeNull();
    // No write happened: lastSeq is untouched by the discarded sample.
    expect((await shareRepo.findById(SHARE_ID))?.lastSeq).toBe(5);
  });

  it("discards a sample with seq equal to lastSeq (not strictly newer)", async () => {
    shareRepo._seed(buildActiveShare({ lastSeq: 5 }));

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-eq-seq",
      seq: 5, // equal to lastSeq = 5
      lat: 10.0,
      lon: 106.0,
      accuracyM: 10,
      capturedAt: capturedAtIso(),
    });

    expect(result).toBeNull();
  });

  it("accepts a sample with seq strictly greater than lastSeq and updates lastSeq", async () => {
    shareRepo._seed(buildActiveShare({ lastSeq: 5 }));

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-new",
      seq: 6, // > lastSeq
      lat: 10.0,
      lon: 106.0,
      accuracyM: 10,
      capturedAt: capturedAtIso(),
    });

    expect(result).not.toBeNull();
    expect(result!.seq).toBe(6);

    // Verify lastSeq is updated: a subsequent seq=6 should now be rejected
    const stale = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "sample-after",
      seq: 6,
      lat: 0,
      lon: 0,
      accuracyM: 1,
      capturedAt: capturedAtIso(),
    });
    expect(stale).toBeNull();
  });

  // ── capturedAt plausibility ───────────────────────────────────────────

  it("throws ValidationError when capturedAt is more than 5 min in the future", async () => {
    shareRepo._seed(buildActiveShare());
    const farFuture = new Date(NOW.getTime() + 6 * 60_000).toISOString(); // 6 min ahead

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s",
        seq: 1,
        lat: 0,
        lon: 0,
        accuracyM: 10,
        capturedAt: farFuture,
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("accepts capturedAt exactly at the 5-minute boundary (edge: should pass)", async () => {
    shareRepo._seed(buildActiveShare());
    // Exactly 5 minutes ahead → allowed (boundary is exclusive: > 5 min is rejected)
    const boundary = new Date(NOW.getTime() + 5 * 60_000).toISOString();

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s-boundary",
        seq: 1,
        lat: 0,
        lon: 0,
        accuracyM: 10,
        capturedAt: boundary,
      })
    ).resolves.not.toThrow();
  });

  // ── Coordinate & accuracy validation ──────────────────────────────────

  it("throws ValidationError when lat is outside [-90, 90]", async () => {
    shareRepo._seed(buildActiveShare());

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s-bad-lat",
        seq: 1,
        lat: 91,
        lon: 106,
        accuracyM: 10,
        capturedAt: capturedAtIso(),
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("throws ValidationError when lon is outside [-180, 180]", async () => {
    shareRepo._seed(buildActiveShare());

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s-bad-lon",
        seq: 1,
        lat: 10,
        lon: -181,
        accuracyM: 10,
        capturedAt: capturedAtIso(),
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("throws ValidationError when accuracy is negative", async () => {
    shareRepo._seed(buildActiveShare());

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s-bad-acc",
        seq: 1,
        lat: 10,
        lon: 106,
        accuracyM: -1,
        capturedAt: capturedAtIso(),
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  // ── capturedAt boundaries (F10 matrix) ──────────────────────────────────

  it("accepts capturedAt exactly equal to server now", async () => {
    shareRepo._seed(buildActiveShare());

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "s-now",
      seq: 1,
      lat: 0,
      lon: 0,
      accuracyM: 10,
      capturedAt: NOW.toISOString(),
    });

    expect(result).not.toBeNull();
    expect(result!.capturedAt.getTime()).toBe(NOW.getTime());
    expect(result!.receivedAt.getTime()).toBe(NOW.getTime());
  });

  it("rejects capturedAt 1 ms beyond the 5-minute boundary", async () => {
    shareRepo._seed(buildActiveShare());
    const justTooFar = new Date(NOW.getTime() + 5 * 60_000 + 1).toISOString();

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        shareId: SHARE_ID,
        clientSampleId: "s-just-too-far",
        seq: 1,
        lat: 0,
        lon: 0,
        accuracyM: 10,
        capturedAt: justTooFar,
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("accepts capturedAt far in the past and stamps received_at from the server clock", async () => {
    shareRepo._seed(buildActiveShare());
    const longAgo = new Date(NOW.getTime() - 60 * 60_000).toISOString();

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "s-old-but-valid",
      seq: 1,
      lat: 0,
      lon: 0,
      accuracyM: 10,
      capturedAt: longAgo,
    });

    expect(result).not.toBeNull();
    // Client timestamp is preserved as-is; freshness derives from received_at.
    expect(result!.capturedAt.getTime()).toBe(NOW.getTime() - 60 * 60_000);
    expect(result!.receivedAt.getTime()).toBe(NOW.getTime());
  });

  it("keeps the newest sample visible when a stale sample arrives after a fresh one", async () => {
    shareRepo._seed(buildActiveShare());

    const fresh = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "s-fresh",
      seq: 10,
      lat: 10.762622,
      lon: 106.660172,
      accuracyM: 12,
      capturedAt: capturedAtIso(),
    });
    expect(fresh).not.toBeNull();

    const stale = await useCase.execute({
      callerId: CALLER_ID,
      shareId: SHARE_ID,
      clientSampleId: "s-stale-late",
      seq: 8,
      lat: 0.5,
      lon: 0.5,
      accuracyM: 12,
      capturedAt: capturedAtIso(),
    });
    expect(stale).toBeNull();

    const [visible] = await shareRepo.listFamilySharesForRecipient(
      FAMILY_ID,
      CALLER_ID
    );
    expect(visible?.latestSample).toMatchObject({
      clientSampleId: "s-fresh",
      seq: 10,
      lat: 10.762622,
    });
    expect((await shareRepo.findById(SHARE_ID))?.lastSeq).toBe(10);
  });
});
