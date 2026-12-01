/**
 * Unit tests for ListMyActiveSharesUseCase (W3-H4 / T11 reconciliation)
 *
 * The app asks "which of my shares are still running?" after sign-in or a
 * restart and drops any local share the server no longer considers active.
 */

import { ListMyActiveSharesUseCase } from "./list-my-active-shares.use-case.js";
import { FakeClock, FakeLocationShareRepository } from "./fakes.js";
import type { ShareRecord } from "./location-share.repository.js";

const NOW = new Date("2026-12-01T10:00:00.000Z");
const CALLER_ID = "user-001";
const FAMILY_MEMBER_ID = "user-002";
const MINUTE = 60 * 1_000;

function share(overrides: Partial<ShareRecord>): ShareRecord {
  return {
    id: "share-x",
    familyId: "fam-001",
    ownerUserId: CALLER_ID,
    state: "ACTIVE",
    visibilityMode: "FAMILY",
    commandId: `cmd-${overrides.id ?? "x"}`,
    startedAt: new Date(NOW.getTime() - 10 * MINUTE),
    expiresAt: new Date(NOW.getTime() + 50 * MINUTE),
    revokedAt: null,
    recipients: [],
    lastSeq: 0,
    ...overrides,
  };
}

describe("ListMyActiveSharesUseCase", () => {
  let clock: FakeClock;
  let repo: FakeLocationShareRepository;
  let useCase: ListMyActiveSharesUseCase;

  beforeEach(() => {
    clock = new FakeClock(NOW);
    repo = new FakeLocationShareRepository();
    useCase = new ListMyActiveSharesUseCase(clock, repo);
  });

  it("returns the caller's active shares, newest first, with recipients", async () => {
    repo._seed(
      share({ id: "older", startedAt: new Date(NOW.getTime() - 30 * MINUTE) })
    );
    repo._seed(
      share({
        id: "newer",
        familyId: "fam-002",
        visibilityMode: "RECIPIENTS",
        recipients: [FAMILY_MEMBER_ID],
      })
    );

    const result = await useCase.execute(CALLER_ID);

    expect(result.map((s) => s.id)).toEqual(["newer", "older"]);
    expect(result[0]).toMatchObject({
      familyId: "fam-002",
      recipients: [FAMILY_MEMBER_ID],
    });
  });

  it("leaves out stopped shares and shares the server clock has expired (T11, T15)", async () => {
    repo._seed(share({ id: "stopped", state: "STOPPED", revokedAt: NOW }));
    repo._seed(share({ id: "expired-state", state: "EXPIRED" }));
    repo._seed(share({ id: "expires-now", expiresAt: NOW }));
    repo._seed(share({ id: "running" }));

    const result = await useCase.execute(CALLER_ID);

    expect(result.map((s) => s.id)).toEqual(["running"]);
  });

  it("never returns another Profile's share, even in the caller's family", async () => {
    repo._seed(share({ id: "theirs", ownerUserId: FAMILY_MEMBER_ID }));

    expect(await useCase.execute(CALLER_ID)).toEqual([]);
  });

  it("uses the server clock, so a share drops out once its expiry passes", async () => {
    repo._seed(
      share({ id: "short", expiresAt: new Date(NOW.getTime() + MINUTE) })
    );
    expect(await useCase.execute(CALLER_ID)).toHaveLength(1);

    clock.advance(MINUTE);

    expect(await useCase.execute(CALLER_ID)).toEqual([]);
  });
});
