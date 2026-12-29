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
 *   ✓ Duplicate commandId → returns existing record (idempotent)
 *   ✓ Race-condition duplicate commandId → re-fetches existing record
 */

import {
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { StartShareUseCase } from "./start-share.use-case.js";
import {
  FakeClock,
  FakeIdGenerator,
  FakeLocationShareRepository,
  FakeTransactionRunner,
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
  clock: FakeClock
) {
  const { familyRepo, familyAccess } = buildFakeAccessPolicy();
  // Seed family memberships
  familyRepo.addMember(FAMILY_ID, CALLER_ID);
  familyRepo.addMember(FAMILY_ID, MEMBER_A);
  familyRepo.addMember(FAMILY_ID, MEMBER_B);

  const ids = new FakeIdGenerator();
  return new StartShareUseCase(
    clock,
    ids,
    familyAccess,
    shareRepo,
    new FakeTransactionRunner()
  );
}

function expiresAtIn(ms: number, from: Date = NOW): string {
  return new Date(from.getTime() + ms).toISOString();
}

// ── Tests ─────────────────────────────────────────────────────────────────

describe("StartShareUseCase", () => {
  let clock: FakeClock;
  let shareRepo: FakeLocationShareRepository;
  let useCase: StartShareUseCase;

  beforeEach(() => {
    clock = new FakeClock(NOW);
    shareRepo = new FakeLocationShareRepository();
    useCase = buildUseCase(shareRepo, clock);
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

  it("rejects an explicitly empty recipient list", async () => {
    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        familyId: FAMILY_ID,
        expiresAt: expiresAtIn(15 * 60 * 1_000),
        commandId: "cmd-empty-recipients",
        recipients: [],
      })
    ).rejects.toBeInstanceOf(ValidationError);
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
      expect(await shareRepo.findByCommandId("cmd-invalid-expiry")).toBeNull();
    }
  );

  // ── Idempotency: duplicate commandId ──────────────────────────────────

  it("returns the existing share when called again with the same commandId", async () => {
    const expiry = expiresAtIn(30 * 60 * 1_000);
    const first = await useCase.execute({
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiry,
      commandId: "cmd-idempotent",
    });

    // Second call – same commandId, same body, sent once the first expiry
    // would no longer be in the future
    clock.advance(31 * 60 * 1_000);
    const second = await useCase.execute({
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiry,
      commandId: "cmd-idempotent",
    });

    expect(second.id).toBe(first.id);
  });

  it.each([
    ["expiry", { expiresAt: expiresAtIn(45 * 60 * 1_000) }],
    ["familyId", { familyId: "fam-other" }],
  ])(
    "answers COMMAND_ID_CONFLICT when the same commandId comes with another %s",
    async (_field, change) => {
      const command = {
        callerId: CALLER_ID,
        familyId: FAMILY_ID,
        expiresAt: expiresAtIn(30 * 60 * 1_000),
        commandId: "cmd-changed",
      };
      await useCase.execute(command);

      await expect(
        useCase.execute({ ...command, ...change })
      ).rejects.toMatchObject({ code: "COMMAND_ID_CONFLICT" });
    }
  );

  it("throws NotFoundError when the caller replays after losing membership", async () => {
    const { familyRepo, familyAccess } = buildFakeAccessPolicy();
    familyRepo.addMember(FAMILY_ID, CALLER_ID);
    const replaying = new StartShareUseCase(
      clock,
      new FakeIdGenerator(),
      familyAccess,
      shareRepo,
      new FakeTransactionRunner()
    );
    const command = {
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiresAtIn(30 * 60 * 1_000),
      commandId: "cmd-left",
    };
    await replaying.execute(command);
    familyRepo.removeMember(FAMILY_ID, CALLER_ID);

    await expect(replaying.execute(command)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  // ── Idempotency: race-condition concurrent duplicate ──────────────────

  it("T15: returns the existing share as expired when its start command is retried", async () => {
    const command = {
      callerId: CALLER_ID,
      familyId: FAMILY_ID,
      expiresAt: expiresAtIn(1),
      commandId: "cmd-expiry",
    };
    const share = await useCase.execute(command);
    clock.advance(1);
    await expect(useCase.execute(command)).resolves.toMatchObject({
      id: share.id,
      state: "EXPIRED",
      revokedAt: null,
    });
  });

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
      override findByCommandId(cmd: string) {
        if (cmd === "cmd-race" && findCalled++ === 0) {
          // First call: appears not to exist yet
          return Promise.resolve(null);
        }
        return super.findByCommandId(cmd);
      }
    })();

    // Seed family members
    // Pre-seed the raced record so the second findByCommandId finds it
    racingRepo._seed(racedRecord);

    // Also set up the familyAccess for this repo
    const { familyRepo: fr, familyAccess: fa } = buildFakeAccessPolicy();
    fr.addMember(FAMILY_ID, CALLER_ID);

    const racingUseCase = new StartShareUseCase(
      clock,
      new FakeIdGenerator(),
      fa,
      racingRepo,
      new FakeTransactionRunner()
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

  it("throws NotFoundError when the commandId exists but belongs to a different user", async () => {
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

    await expect(
      useCase.execute({
        callerId: CALLER_ID,
        familyId: FAMILY_ID,
        expiresAt: expiresAtIn(30 * 60 * 1_000),
        commandId: "cmd-collision",
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  // ── Security: race-condition where winning insert belongs to another user ──

  it("throws NotFoundError when COMMAND_ID_CONFLICT race resolves to a different user's record", async () => {
    // Scenario: two different users race the same commandId.
    // User A wins the INSERT; user B's INSERT fails with COMMAND_ID_CONFLICT.
    // On re-fetch, B must receive 404, not A's share details.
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

    let findCalled = 0;
    const racingRepo = new (class extends FakeLocationShareRepository {
      override findByCommandId(cmd: string) {
        // First call (pre-create check): appears not to exist yet for user B
        if (cmd === "cmd-cross-user-race" && findCalled++ === 0) {
          return Promise.resolve(null);
        }
        // Second call (post-CONFLICT re-fetch): returns user A's record
        return super.findByCommandId(cmd);
      }
    })();

    // Pre-seed user A's record (the race winner)
    racingRepo._seed(userARecord);

    const { familyRepo: fr, familyAccess: fa } = buildFakeAccessPolicy();
    fr.addMember(FAMILY_ID, CALLER_ID);

    const racingUseCase = new StartShareUseCase(
      clock,
      new FakeIdGenerator(),
      fa,
      racingRepo,
      new FakeTransactionRunner()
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
