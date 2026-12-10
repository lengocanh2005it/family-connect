/**
 * Unit tests for GetFamilyLocationsUseCase (W1-T9)
 *
 * Seams under test: GetFamilyLocationsUseCase.execute(callerId, familyId)
 *
 * Test cases:
 *   ✓ Outsider (non-member) gets NotFoundError (404)
 *   ✓ Family member sees locations of members sharing with the whole family
 *   ✓ Caller not in a RECIPIENTS share does NOT see that member's location
 *   ✓ Caller IS in a RECIPIENTS share → sees that member's location
 *   ✓ Share with no sample yet → UNKNOWN freshness, all location fields null
 *   ✓ Fresh sample (received < 2 min ago) → FRESH freshness
 *   ✓ Stale sample (received > 2 min ago, share still active) → STALE
 *   ✓ Share is revoked → SHARING_OFF
 *   ✓ Share is expired → SHARING_OFF
 *   ✓ ACCURACY_LOW flag when accuracy > 100 m
 *   ✓ capturedAt implausible (future skew) → UNKNOWN (via domain rule)
 */

import { NotFoundError } from "../../../shared/domain-error.js";
import { GetFamilyLocationsUseCase } from "./get-family-locations.use-case.js";
import {
  FakeClock,
  FakeLocationShareRepository,
  buildFakeAccessPolicy,
} from "./fakes.js";
import type { ShareRecord, SampleRecord } from "./location-share.repository.js";

// ── Fixtures ──────────────────────────────────────────────────────────────

const NOW = new Date("2026-11-27T10:00:00.000Z");
const FAMILY_ID = "fam-001";
const CALLER_ID = "user-caller";
const MEMBER_A = "user-a";
const MEMBER_B = "user-b";
const OUTSIDER_ID = "user-outsider";

const TWO_MIN_MS = 2 * 60 * 1_000;

function makeShare(
  overrides: { id: string; ownerUserId: string } & Partial<
    Omit<ShareRecord, "id" | "ownerUserId">
  >
): ShareRecord {
  return {
    familyId: FAMILY_ID,
    state: "ACTIVE",
    visibilityMode: "FAMILY",
    commandId: `cmd-${overrides.id}`,
    startedAt: new Date(NOW.getTime() - 60_000),
    expiresAt: new Date(NOW.getTime() + 30 * 60_000),
    revokedAt: null,
    recipients: [],
    lastSeq: 0,
    ...overrides,
  };
}

function makeSample(
  shareId: string,
  overrides: Partial<SampleRecord> = {}
): SampleRecord {
  return {
    id: `sample-${shareId}`,
    shareId,
    clientSampleId: `client-${shareId}`,
    seq: 1,
    lat: 10.762622,
    lon: 106.660172,
    accuracyM: 15,
    capturedAt: new Date(NOW.getTime() - 10_000),
    receivedAt: new Date(NOW.getTime() - 10_000),
    batteryPct: null,
    ...overrides,
  };
}

function buildUseCase(
  shareRepo: FakeLocationShareRepository,
  clock: FakeClock
) {
  const { familyRepo, familyAccess } = buildFakeAccessPolicy();
  familyRepo.addMember(FAMILY_ID, CALLER_ID);
  familyRepo.addMember(FAMILY_ID, MEMBER_A);
  familyRepo.addMember(FAMILY_ID, MEMBER_B);
  return new GetFamilyLocationsUseCase(clock, familyAccess, shareRepo);
}

// ── Tests ─────────────────────────────────────────────────────────────────

describe("GetFamilyLocationsUseCase", () => {
  let clock: FakeClock;
  let shareRepo: FakeLocationShareRepository;
  let useCase: GetFamilyLocationsUseCase;

  beforeEach(() => {
    clock = new FakeClock(NOW);
    shareRepo = new FakeLocationShareRepository();
    useCase = buildUseCase(shareRepo, clock);
  });

  it.each([-1, 0, 1])(
    "T15: evaluates location at expiry %+i ms",
    async (offset) => {
      const share = makeShare({
        id: "s1",
        ownerUserId: MEMBER_A,
        expiresAt: NOW,
      });
      const sample = makeSample(share.id);
      shareRepo._seed(share);
      shareRepo._seedSample(sample);
      clock.advance(offset);

      const active = offset < 0;
      const result = await useCase.execute(CALLER_ID, FAMILY_ID);
      expect(result.serverTime).toBe(
        new Date(NOW.getTime() + offset).toISOString()
      );
      expect(result.members).toHaveLength(1);
      expect(result.members[0]).toMatchObject({
        shareId: share.id,
        expiresAt: NOW.toISOString(),
        status: active ? "ACTIVE" : "EXPIRED",
        freshness: active ? "FRESH" : "SHARING_OFF",
        lat: active ? sample.lat : null,
        lon: active ? sample.lon : null,
        receivedAt: active ? sample.receivedAt.toISOString() : null,
      });
    }
  );

  // ── Authorization ─────────────────────────────────────────────────────

  it("throws NotFoundError when caller is not a family member (outsider)", async () => {
    // Build separate useCase with outsider not added to family
    const { familyAccess } = buildFakeAccessPolicy();
    // outsider NOT added
    const outsiderCase = new GetFamilyLocationsUseCase(
      clock,
      familyAccess,
      shareRepo
    );

    await expect(
      outsiderCase.execute(OUTSIDER_ID, FAMILY_ID)
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  // ── Recipient filter ──────────────────────────────────────────────────

  it("returns location for a FAMILY-visible share", async () => {
    const share = makeShare({ id: "s1", ownerUserId: MEMBER_A });
    shareRepo._seed(share);
    shareRepo._seedSample(makeSample("s1"));

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members).toHaveLength(1);
    expect(result.members[0]!.userId).toBe(MEMBER_A);
    expect(result.members[0]!.lat).toBe(10.762622);
  });

  it("hides location when caller is NOT in RECIPIENTS list", async () => {
    const share = makeShare({
      id: "s-priv",
      ownerUserId: MEMBER_A,
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_B], // CALLER_ID not included
    });
    shareRepo._seed(share);
    shareRepo._seedSample(makeSample("s-priv"));

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    // CALLER is not a recipient → not visible
    expect(result.members).toHaveLength(0);
  });

  it("shows location when caller IS in RECIPIENTS list", async () => {
    const share = makeShare({
      id: "s-recip",
      ownerUserId: MEMBER_A,
      visibilityMode: "RECIPIENTS",
      recipients: [CALLER_ID, MEMBER_B],
    });
    shareRepo._seed(share);
    shareRepo._seedSample(makeSample("s-recip"));

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members).toHaveLength(1);
    expect(result.members[0]!.userId).toBe(MEMBER_A);
  });

  // ── Freshness: UNKNOWN (no sample) ───────────────────────────────────

  it("returns UNKNOWN freshness with null location fields when no sample received", async () => {
    shareRepo._seed(makeShare({ id: "s-nosample", ownerUserId: MEMBER_A }));
    // No sample seeded

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    const member = result.members[0]!;
    expect(member.freshness).toBe("UNKNOWN");
    expect(member.lat).toBeNull();
    expect(member.lon).toBeNull();
    expect(member.accuracy).toBeNull();
    expect(member.capturedAt).toBeNull();
    expect(member.receivedAt).toBeNull();
  });

  // ── Freshness: FRESH ──────────────────────────────────────────────────

  it("returns FRESH when sample received_at is within 2 minutes", async () => {
    shareRepo._seed(makeShare({ id: "s-fresh", ownerUserId: MEMBER_A }));
    // receivedAt 90 seconds ago (< 2 min window)
    shareRepo._seedSample(
      makeSample("s-fresh", {
        receivedAt: new Date(NOW.getTime() - 90_000),
      })
    );

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members[0]!.freshness).toBe("FRESH");
  });

  it("returns FRESH at exactly the 2-minute boundary (boundary inclusive)", async () => {
    shareRepo._seed(
      makeShare({ id: "s-fresh-boundary", ownerUserId: MEMBER_A })
    );
    shareRepo._seedSample(
      makeSample("s-fresh-boundary", {
        receivedAt: new Date(NOW.getTime() - TWO_MIN_MS),
      })
    );

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);
    expect(result.members[0]!.freshness).toBe("FRESH");
  });

  // ── Freshness: STALE ──────────────────────────────────────────────────

  it("returns STALE when sample received_at is older than 2 minutes but share is still active", async () => {
    shareRepo._seed(makeShare({ id: "s-stale", ownerUserId: MEMBER_A }));
    shareRepo._seedSample(
      makeSample("s-stale", {
        receivedAt: new Date(NOW.getTime() - TWO_MIN_MS - 1), // just past the 2-min window
      })
    );

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members[0]!.freshness).toBe("STALE");
  });

  // ── Freshness: SHARING_OFF (revoked/expired) ──────────────────────────

  it("returns SHARING_OFF for a revoked share", async () => {
    shareRepo._seed(
      makeShare({
        id: "s-revoked",
        ownerUserId: MEMBER_A,
        revokedAt: new Date(NOW.getTime() - 60_000),
      })
    );
    shareRepo._seedSample(makeSample("s-revoked"));

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members[0]!.freshness).toBe("SHARING_OFF");
  });

  it("returns SHARING_OFF for an expired share", async () => {
    shareRepo._seed(
      makeShare({
        id: "s-expired",
        ownerUserId: MEMBER_A,
        expiresAt: new Date(NOW.getTime() - 1), // just expired
      })
    );
    shareRepo._seedSample(makeSample("s-expired"));

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members[0]!.freshness).toBe("SHARING_OFF");
  });

  // ── ACCURACY_LOW flag ─────────────────────────────────────────────────

  it("sets accuracyLow = true when accuracy > 100 m", async () => {
    shareRepo._seed(makeShare({ id: "s-lowac", ownerUserId: MEMBER_A }));
    shareRepo._seedSample(
      makeSample("s-lowac", {
        accuracyM: 150,
        receivedAt: new Date(NOW.getTime() - 10_000),
      })
    );

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members[0]!.accuracyLow).toBe(true);
    expect(result.members[0]!.freshness).toBe("FRESH");
  });

  it("sets accuracyLow = false when accuracy <= 100 m", async () => {
    shareRepo._seed(makeShare({ id: "s-highac", ownerUserId: MEMBER_A }));
    shareRepo._seedSample(
      makeSample("s-highac", {
        accuracyM: 100,
        receivedAt: new Date(NOW.getTime() - 10_000),
      })
    );

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members[0]!.accuracyLow).toBe(false);
  });

  // ── capturedAt implausible → UNKNOWN ─────────────────────────────────

  it("returns UNKNOWN when capturedAt is implausibly far in the future", async () => {
    shareRepo._seed(makeShare({ id: "s-skew", ownerUserId: MEMBER_A }));
    shareRepo._seedSample(
      makeSample("s-skew", {
        // capturedAt is 6 minutes in the future – implausible
        capturedAt: new Date(NOW.getTime() + 6 * 60_000),
        receivedAt: new Date(NOW.getTime() - 5_000),
      })
    );

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members[0]!.freshness).toBe("UNKNOWN");
  });

  // ── Multiple members ──────────────────────────────────────────────────

  it("returns all visible sharing members in the result", async () => {
    const shareA = makeShare({ id: "sa", ownerUserId: MEMBER_A });
    const shareB = makeShare({ id: "sb", ownerUserId: MEMBER_B });
    shareRepo._seed(shareA);
    shareRepo._seed(shareB);
    shareRepo._seedSample(makeSample("sa"));
    shareRepo._seedSample(makeSample("sb"));

    const result = await useCase.execute(CALLER_ID, FAMILY_ID);

    expect(result.members).toHaveLength(2);
    const userIds = result.members.map((m) => m.userId).sort();
    expect(userIds).toEqual([MEMBER_A, MEMBER_B].sort());
  });

  it("returns empty members list when no active shares in family", async () => {
    const result = await useCase.execute(CALLER_ID, FAMILY_ID);
    expect(result.members).toHaveLength(0);
    expect(result.familyId).toBe(FAMILY_ID);
  });
});
