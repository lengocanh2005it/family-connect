/**
 * Unit tests for StartShareUseCase (W1-T6)
 *
 * Seams under test: StartShareUseCase.execute(StartShareCommand)
 *
 * Test cases:
 *   ✓ Create a share successfully for the whole family
 *   ✓ Create a share successfully with explicit recipients
 *   ✓ Outsider (non-member) gets NotFoundError (→ 404)
 *   ✓ Recipient outside the family is rejected (NotFoundError)
 *   ✓ Preserve any valid future expiry and reject invalid or elapsed timestamps
 *   ✓ Duplicate commandId + same body → returns existing record (idempotent)
 *   ✓ Duplicate commandId + changed body → ConflictError COMMAND_ID_CONFLICT
 *   ✓ Duplicate commandId after the caller lost membership → NotFoundError
 *   ✓ Race-condition duplicate commandId → re-fetches existing record
 */

import {
  ConflictError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { StartShareUseCase } from "./start-share.use-case.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  FakeClock,
  FakeFamilyRepository,
  FakeIdGenerator,
  FakeLocationShareRepository,
  buildFakeAccessPolicy,
} from "./fakes.js";

// ── Fixtures ──────────────────────────────────────────────────────────────

const NOW = new Date("2026-11-27T10:00:00.000Z");
const FAMILY_ID = "fam-001";
const CALLER_ID = "user-001";
const MEMBER_A = "user-002";
const MEMBER_B = "user-003";
const OUTSIDER_ID = "user-outsider";

function buildUseCase(
  shareRepo: FakeLocationShareRepository,
  clock: FakeClock,
  familyRepo = buildFakeAccessPolicy().familyRepo
) {
  const familyAccess = new FamilyAccessPolicy(familyRepo);
  // Seed family memberships
  familyRepo.addMember(FAMILY_ID, CALLER_ID);
  familyRepo.addMember(FAMILY_ID, MEMBER_A);
  familyRepo.addMember(FAMILY_ID, MEMBER_B);

  // Mirror memberships in shareRepo for recipient validation
  shareRepo.addFamilyMember(FAMILY_ID, CALLER_ID);
  shareRepo.addFamilyMember(FAMILY_ID, MEMBER_A);
  shareRepo.addFamilyMember(FAMILY_ID, MEMBER_B);

  const ids = new FakeIdGenerator();
  return new StartShareUseCase(clock, ids, familyAccess, shareRepo);
}

function expiresAtIn(ms: number, from: Date = NOW): string {
  return new Date(from.getTime() + ms).toISOString();
}

// ── Tests ─────────────────────────────────────────────────────────────────

describe("StartShareUseCase", () => {
  let clock: FakeClock;
  let shareRepo: FakeLocationShareRepository;
  let familyRepo: FakeFamilyRepository;
  let useCase: StartShareUseCase;

  beforeEach(() => {
    clock = new FakeClock(NOW);
    shareRepo = new FakeLocationShareRepository();
    familyRepo = new FakeFamilyRepository();
    useCase = buildUseCase(shareRepo, clock, familyRepo);
  });

  // ── Happy path: whole family ───────────────────────────────────────────

  it("creates a share for the whole family when no recipients given", async () => {
    const expiry = expiresAtIn(30 * 60 * 1_000); // 30 min from now
    const result = await useCase.execute({
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiry,
      commandId: "cmd-001",
    });

    expect(result.ownerUserId).toBe(CALLER_ID);
    expect(result.familyId).toBe(FAMILY_ID);
    expect(result.state).toBe("ACTIVE");
    expect(result.visibilityMode).toBe("FAMILY");
    expect(result.recipients).toHaveLength(0);
    expect(result.commandId).toBe("cmd-001");
    expect(result.expiresAt.toISOString()).toBe(expiry);
  });

  // ── Happy path: specific recipients ───────────────────────────────────

  it("creates a share with specific recipients (all in family)", async () => {
    const result = await useCase.execute({
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiresAtIn(15 * 60 * 1_000),
      commandId: "cmd-002",
      recipients: [MEMBER_A, MEMBER_B],
    });

    expect(result.visibilityMode).toBe("RECIPIENTS");
    expect(result.recipients).toEqual(
      expect.arrayContaining([MEMBER_A, MEMBER_B])
    );
    expect(result.recipients).toHaveLength(2);
  });

  // ── Authorization: outsider ────────────────────────────────────────────

  it("throws NotFoundError when the caller is not a family member (outsider)", async () => {
    await expect(
      useCase.execute({
        callerId: OUTSIDER_ID,
        familyId: FAMILY_ID,
        expiresAt: expiresAtIn(30 * 60 * 1_000),
        commandId: "cmd-outsider",
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  // ── Authorization: recipient outside family ────────────────────────────

  it("throws NotFoundError when a recipient is not in the family", async () => {
    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        familyId: FAMILY_ID,
        expiresAt: expiresAtIn(30 * 60 * 1_000),
        commandId: "cmd-bad-recipient",
        recipients: [MEMBER_A, OUTSIDER_ID],
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it.each([2, 24 * 30])(
    "keeps an expiry %i hours in the future",
    async (hours) => {
      const expiry = expiresAtIn(hours * 60 * 60 * 1_000);
      const result = await useCase.execute({
        callerId: CALLER_ID,
        familyId: FAMILY_ID,
        expiresAt: expiry,
        commandId: "cmd-long-share",
      });

      expect(result.expiresAt.toISOString()).toBe(expiry);
    }
  );

  it.each(["invalid", expiresAtIn(-1), expiresAtIn(0)])(
    "rejects expiry %s on creation",
    async (expiresAt) => {
      await expect(
        useCase.execute({
          callerId: CALLER_ID,
          familyId: FAMILY_ID,
          expiresAt,
          commandId: "cmd-invalid-expiry",
        })
      ).rejects.toBeInstanceOf(ValidationError);
      expect(
        await shareRepo.findByCommandId(CALLER_ID, "cmd-invalid-expiry")
      ).toBeNull();
    }
  );

  // ── Idempotency: duplicate commandId ──────────────────────────────────

  it("returns the existing share when called again with the same body", async () => {
    const original = {
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiresAtIn(30 * 60 * 1_000),
      commandId: "cmd-idempotent",
      recipients: [MEMBER_A, MEMBER_B],
    };
    const first = await useCase.execute(original);

    // The retry arrives after the expiry passed, with recipients reordered and
    // repeated. It is still the same command, so it replays the stored share.
    clock.advance(31 * 60 * 1_000);
    const second = await useCase.execute({
      ...original,
      recipients: [MEMBER_B, MEMBER_A, MEMBER_B],
    });

    expect(second).toEqual(first);
  });

  it.each([
    ["familyId", { familyId: "fam-other" }],
    ["expiry", { expiresAt: expiresAtIn(45 * 60 * 1_000) }],
    ["recipients", { recipients: [MEMBER_A] }],
    ["recipients removed", { recipients: undefined }],
  ])(
    "rejects the same commandId with a changed %s (409 COMMAND_ID_CONFLICT)",
    async (_field, change) => {
      const original = {
        callerId: CALLER_ID,
        familyId: FAMILY_ID,
        expiresAt: expiresAtIn(30 * 60 * 1_000),
        commandId: "cmd-changed",
        recipients: [MEMBER_A, MEMBER_B],
      };
      await useCase.execute(original);

      const retry = useCase.execute({ ...original, ...change });

      await expect(retry).rejects.toBeInstanceOf(ConflictError);
      await expect(retry).rejects.toMatchObject({
        code: "COMMAND_ID_CONFLICT",
      });
    }
  );

  it("returns NotFoundError on replay after the caller lost membership", async () => {
    const command = {
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiresAtIn(30 * 60 * 1_000),
      commandId: "cmd-left-family",
    };
    await useCase.execute(command);
    familyRepo.removeMember(FAMILY_ID, CALLER_ID);

    // Membership is checked before the body, so a changed body is also 404.
    await expect(useCase.execute(command)).rejects.toBeInstanceOf(
      NotFoundError
    );
    await expect(
      useCase.execute({ ...command, familyId: "fam-other" })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  // ── Idempotency: race-condition concurrent duplicate ──────────────────

  it("handles race-condition duplicate (repo throws COMMAND_ID_CONFLICT) by re-fetching", async () => {
    const expiry = expiresAtIn(30 * 60 * 1_000);

    // Manually seed a record so findByCommandId would have returned it,
    // but simulate the race: first findByCommandId returns null (the record
    // didn't exist yet when we looked), then create() throws COMMAND_ID_CONFLICT.
    // We achieve this by pre-seeding the repo AFTER the first findByCommandId
    // would have been called. We use a wrapper repo that returns null once then
    // the real data.
    const racedRecord = {
      id: "raced-id",
      familyId: FAMILY_ID,
      ownerUserId: CALLER_ID,
      state: "ACTIVE" as const,
      visibilityMode: "FAMILY" as const,
      commandId: "cmd-race",
      startedAt: NOW,
      expiresAt: new Date(NOW.getTime() + 30 * 60 * 1_000),
      revokedAt: null,
      recipients: [],
      lastSeq: 0,
    };

    // Build a repo that simulates the race condition:
    // findByCommandId → null on first call, then returns the record after CONFLICT
    let findCalled = 0;
    const racingRepo = new (class extends FakeLocationShareRepository {
      override findByCommandId(owner: string, cmd: string) {
        if (cmd === "cmd-race" && findCalled++ === 0) {
          // First call: appears not to exist yet
          return Promise.resolve(null);
        }
        return super.findByCommandId(owner, cmd);
      }
    })();

    // Seed family members
    racingRepo.addFamilyMember(FAMILY_ID, CALLER_ID);

    // Pre-seed the raced record so the second findByCommandId finds it
    racingRepo._seed(racedRecord);

    // Also set up the familyAccess for this repo
    const { familyRepo: fr, familyAccess: fa } = buildFakeAccessPolicy();
    fr.addMember(FAMILY_ID, CALLER_ID);

    const racingUseCase = new StartShareUseCase(
      clock,
      new FakeIdGenerator(),
      fa,
      racingRepo
    );

    const result = await racingUseCase.execute({
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiry,
      commandId: "cmd-race",
    });

    // Should have returned the raced record (re-fetch after CONFLICT)
    expect(result.id).toBe("raced-id");
  });

  // ── Security: commandId from another user does not leak ───────────────

  it("creates the caller's own share when another user already used the commandId", async () => {
    // Another user created a share with the same commandId
    const anotherUsersRecord = {
      id: "another-id",
      familyId: FAMILY_ID,
      ownerUserId: "other-user",
      state: "ACTIVE" as const,
      visibilityMode: "FAMILY" as const,
      commandId: "cmd-collision",
      startedAt: NOW,
      expiresAt: new Date(NOW.getTime() + 30 * 60 * 1_000),
      revokedAt: null,
      recipients: [],
      lastSeq: 0,
    };
    shareRepo._seed(anotherUsersRecord);

    // The key is scoped to its owner: the other user can neither block the
    // caller's command nor have their share returned to the caller.
    const mine = await useCase.execute({
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiresAtIn(30 * 60 * 1_000),
      commandId: "cmd-collision",
    });

    expect(mine.id).not.toBe("another-id");
    expect(mine.ownerUserId).toBe(CALLER_ID);
    expect(await shareRepo.findById("another-id")).toEqual(anotherUsersRecord);
  });

  // ── Security: race-condition where winning insert belongs to another user ──

  it("throws NotFoundError if a lookup ever returns a different user's record", async () => {
    // Defence in depth: the repository scopes commandId to its owner, but if a
    // lookup ever returned another user's share, B must get 404, not A's share.
    const userARecord = {
      id: "user-a-share",
      familyId: FAMILY_ID,
      ownerUserId: "user-a", // different from CALLER_ID (user B)
      state: "ACTIVE" as const,
      visibilityMode: "FAMILY" as const,
      commandId: "cmd-cross-user-race",
      startedAt: NOW,
      expiresAt: new Date(NOW.getTime() + 30 * 60 * 1_000),
      revokedAt: null,
      recipients: [],
      lastSeq: 0,
    };

    const racingRepo = new (class extends FakeLocationShareRepository {
      // A broken lookup that ignores the owner
      override findByCommandId(_owner: string, cmd: string) {
        return super.findByCommandId("user-a", cmd);
      }
    })();

    racingRepo.addFamilyMember(FAMILY_ID, CALLER_ID);
    // Pre-seed user A's record (the race winner)
    racingRepo._seed(userARecord);

    const { familyRepo: fr, familyAccess: fa } = buildFakeAccessPolicy();
    fr.addMember(FAMILY_ID, CALLER_ID);

    const racingUseCase = new StartShareUseCase(
      clock,
      new FakeIdGenerator(),
      fa,
      racingRepo
    );

    // User B (CALLER_ID) should get 404, not user A's share
    await expect(
      racingUseCase.execute({
        callerId: CALLER_ID, // user B
        familyId: FAMILY_ID,
        expiresAt: expiresAtIn(30 * 60 * 1_000),
        commandId: "cmd-cross-user-race",
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  // ── Deduplication: duplicate recipients in input ───────────────────────

  it("deduplicates recipient IDs before persisting (no duplicate rows)", async () => {
    const result = await useCase.execute({
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiresAtIn(30 * 60 * 1_000),
      commandId: "cmd-dedup-recipients",
      // MEMBER_A appears twice
      recipients: [MEMBER_A, MEMBER_B, MEMBER_A],
    });

    expect(result.visibilityMode).toBe("RECIPIENTS");
    // Should contain each member exactly once
    expect(result.recipients).toHaveLength(2);
    expect(new Set(result.recipients).size).toBe(2);
    expect(result.recipients).toEqual(
      expect.arrayContaining([MEMBER_A, MEMBER_B])
    );
  });
});
