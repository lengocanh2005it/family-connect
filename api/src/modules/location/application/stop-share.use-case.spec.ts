/**
 * Unit tests for StopShareUseCase (W1-T8)
 *
 * Seams under test: StopShareUseCase.execute(StopShareCommand)
 *
 * Test cases:
 *   ✓ Stops an active share successfully
 *   ✓ Stopping an already-stopped share is idempotent (returns current state)
 *   ✓ Stopping an expired share is idempotent (returns current state)
 *   ✓ Stopping a share that does not exist → NotFoundError (404)
 *   ✓ Stopping a share that belongs to another user → NotFoundError (404)
 *   ✓ revokedAt is set to the server clock time, never the client's
 */

import { NotFoundError } from "../../../shared/domain-error.js";
import { StopShareUseCase } from "./stop-share.use-case.js";
import {
  buildFakeAccessPolicy,
  FakeClock,
  FakeFamilyRepository,
  FakeLocationShareRepository,
} from "./fakes.js";
import type { ShareRecord } from "./location-share.repository.js";

// ── Fixtures ──────────────────────────────────────────────────────────────

const NOW = new Date("2026-11-27T10:00:00.000Z");
const CALLER_ID = "user-001";
const OTHER_USER_ID = "user-other";
const FAMILY_ID = "fam-001";

function makeActiveShare(overrides: Partial<ShareRecord> = {}): ShareRecord {
  return {
    id: "share-001",
    familyId: FAMILY_ID,
    ownerUserId: CALLER_ID,
    state: "ACTIVE",
    visibilityMode: "FAMILY",
    commandId: "cmd-stop-test",
    startedAt: new Date(NOW.getTime() - 10 * 60 * 1_000),
    expiresAt: new Date(NOW.getTime() + 50 * 60 * 1_000),
    revokedAt: null,
    recipients: [],
    lastSeq: 0,
    ...overrides,
  };
}

function buildUseCase(repo: FakeLocationShareRepository, clock: FakeClock) {
  const { familyRepo, familyAccess } = buildFakeAccessPolicy();
  familyRepo.addMember(FAMILY_ID, CALLER_ID);
  return {
    familyRepo,
    useCase: new StopShareUseCase(clock, familyAccess, repo),
  };
}

// ── Tests ─────────────────────────────────────────────────────────────────

describe("StopShareUseCase", () => {
  let clock: FakeClock;
  let shareRepo: FakeLocationShareRepository;
  let useCase: StopShareUseCase;
  let familyRepo: FakeFamilyRepository;

  beforeEach(() => {
    clock = new FakeClock(NOW);
    shareRepo = new FakeLocationShareRepository();
    ({ familyRepo, useCase } = buildUseCase(shareRepo, clock));
  });

  it("returns 404 to an owner who is no longer an active family member", async () => {
    shareRepo._seed(makeActiveShare());
    familyRepo.removeMember(FAMILY_ID, CALLER_ID);

    await expect(
      useCase.execute({ callerId: CALLER_ID, shareId: "share-001" })
    ).rejects.toThrow(NotFoundError);
    expect((await shareRepo.findById("share-001"))?.state).toBe("ACTIVE");
  });

  // ── Happy path ────────────────────────────────────────────────────────

  it("stops an active share and sets state to STOPPED", async () => {
    shareRepo._seed(makeActiveShare());

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: "share-001",
    });

    expect(result.state).toBe("STOPPED");
    expect(result.revokedAt).toEqual(NOW);
  });

  it("sets revokedAt to the server clock time", async () => {
    shareRepo._seed(makeActiveShare());
    // Advance clock to simulate a different time
    clock.advance(5 * 60 * 1_000); // +5 min
    const expectedTime = clock.now();

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: "share-001",
    });

    expect(result.revokedAt).toEqual(expectedTime);
  });

  // ── Idempotency ───────────────────────────────────────────────────────

  it("is idempotent: stopping an already-STOPPED share returns STOPPED state", async () => {
    const stoppedShare = makeActiveShare({
      state: "STOPPED",
      revokedAt: new Date(NOW.getTime() - 2 * 60 * 1_000),
    });
    shareRepo._seed(stoppedShare);

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: "share-001",
    });

    expect(result.state).toBe("STOPPED");
    // revokedAt should NOT be updated (original time preserved)
    expect(result.revokedAt).toEqual(stoppedShare.revokedAt);
  });

  it("is idempotent: stopping an EXPIRED share returns EXPIRED state", async () => {
    const expiredShare = makeActiveShare({
      state: "EXPIRED",
      expiresAt: new Date(NOW.getTime() - 60 * 1_000),
      revokedAt: null,
    });
    shareRepo._seed(expiredShare);

    const result = await useCase.execute({
      callerId: CALLER_ID,
      shareId: "share-001",
    });

    expect(result.state).toBe("EXPIRED");
  });

  // ── Authorization ─────────────────────────────────────────────────────

  it("throws NotFoundError when the share does not exist", async () => {
    await expect(
      useCase.execute({ callerId: CALLER_ID, shareId: "non-existent" })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws NotFoundError when the share belongs to another user", async () => {
    shareRepo._seed(makeActiveShare({ ownerUserId: OTHER_USER_ID }));

    await expect(
      useCase.execute({ callerId: CALLER_ID, shareId: "share-001" })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("does NOT reveal share existence to unauthorized callers (same error shape)", async () => {
    // A stopped share that belongs to another user
    shareRepo._seed(
      makeActiveShare({ ownerUserId: OTHER_USER_ID, state: "STOPPED" })
    );

    await expect(
      useCase.execute({ callerId: CALLER_ID, shareId: "share-001" })
    ).rejects.toBeInstanceOf(NotFoundError);
  });
});
