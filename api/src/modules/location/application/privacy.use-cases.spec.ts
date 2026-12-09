/**
 * Unit tests for the privacy use cases (issue #49).
 *
 * Seams under test:
 *   - GetPrivacyOverviewUseCase.execute(profileId)
 *   - StopAllSharingUseCase.execute(profileId, commandId)
 *   - RequestDataDeletionUseCase.execute(profileId, requestId)
 *
 * The fake below is a plain in-memory implementation of the PrivacyRepository
 * port: it stores rows and never applies policy of its own.
 */

import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  GetPrivacyOverviewUseCase,
  RequestDataDeletionUseCase,
  StopAllSharingUseCase,
} from "./privacy.use-cases.js";
import {
  PrivacyRepository,
  type DeletionRequestRow,
  type FamilyMemberView,
  type PrivacyShareRow,
} from "./privacy.repository.js";
import { FakeClock, FakeTransactionRunner } from "./fakes.js";

// ── Fixtures ──────────────────────────────────────────────────────────────

const NOW = new Date("2026-11-27T10:00:00.000Z");
const PROFILE_ID = "profile-001";
const FAMILY_ID = "family-001";
const OTHER_FAMILY_ID = "family-002";

type StoredShare = PrivacyShareRow & {
  ownerId: string;
  state: "ACTIVE" | "STOPPED";
};

function makeShare(overrides: Partial<StoredShare> = {}): StoredShare {
  return {
    id: "share-001",
    ownerId: PROFILE_ID,
    familyId: FAMILY_ID,
    state: "ACTIVE",
    visibilityMode: "FAMILY",
    recipients: [],
    startedAt: new Date("2026-11-27T09:00:00.000Z"),
    expiresAt: new Date("2026-11-27T11:00:00.000Z"),
    ...overrides,
  };
}

function member(
  familyId: string,
  userId: string,
  displayName: string
): FamilyMemberView {
  return { familyId, userId, displayName };
}

// ── FakePrivacyRepository ─────────────────────────────────────────────────

class FakePrivacyRepository extends PrivacyRepository {
  readonly shares: StoredShare[] = [];
  readonly members: FamilyMemberView[] = [];
  private readonly commands = new Set<string>();
  private readonly deletions: Map<string, DeletionRequestRow> = new Map();
  private readonly aliases: Map<string, string> = new Map();

  constructor(private readonly clock: FakeClock) {
    super();
  }

  addShare(share: StoredShare): void {
    this.shares.push(share);
  }

  addMember(row: FamilyMemberView): void {
    this.members.push(row);
  }

  resolveDeletion(requestId: string): void {
    const request = this.deletions.get(`${PROFILE_ID}::${requestId}`)!;
    this.deletions.set(`${PROFILE_ID}::${requestId}`, {
      ...request,
      state: "RESOLVED",
      resolvedAt: this.clock.now(),
    });
  }

  activeSharesFor(profileId: string): StoredShare[] {
    return this.shares.filter(
      (share) => share.ownerId === profileId && share.state === "ACTIVE"
    );
  }

  listActiveShares(
    _tx: TransactionContext,
    profileId: string,
    now: Date
  ): Promise<PrivacyShareRow[]> {
    return Promise.resolve(
      this.shares.filter(
        (share) =>
          share.ownerId === profileId &&
          share.state === "ACTIVE" &&
          share.expiresAt > now
      )
    );
  }

  listActiveMembers(
    _tx: TransactionContext,
    familyIds: string[]
  ): Promise<FamilyMemberView[]> {
    return Promise.resolve(
      this.members.filter((row) => familyIds.includes(row.familyId))
    );
  }

  lockProfile(): Promise<void> {
    return Promise.resolve();
  }

  findStopAllCommand(
    _tx: TransactionContext,
    profileId: string,
    commandId: string
  ): Promise<boolean> {
    return Promise.resolve(this.commands.has(`${profileId}::${commandId}`));
  }

  revokeActiveShares(
    _tx: TransactionContext,
    profileId: string,
    now: Date
  ): Promise<void> {
    for (const share of this.shares) {
      if (
        share.ownerId === profileId &&
        share.state === "ACTIVE" &&
        share.expiresAt > now
      ) {
        share.state = "STOPPED";
      }
    }
    return Promise.resolve();
  }

  recordStopAllCommand(
    _tx: TransactionContext,
    profileId: string,
    commandId: string
  ): Promise<void> {
    this.commands.add(`${profileId}::${commandId}`);
    return Promise.resolve();
  }

  findDeletionByRequestId(
    _tx: TransactionContext,
    profileId: string,
    requestId: string
  ): Promise<DeletionRequestRow | null> {
    const canonical =
      this.aliases.get(`${profileId}::${requestId}`) ?? requestId;
    return Promise.resolve(
      this.deletions.get(`${profileId}::${canonical}`) ?? null
    );
  }

  findPendingDeletion(
    _tx: TransactionContext,
    profileId: string
  ): Promise<DeletionRequestRow | null> {
    for (const [key, request] of this.deletions) {
      if (key.startsWith(`${profileId}::`) && request.state === "PENDING") {
        return Promise.resolve(request);
      }
    }
    return Promise.resolve(null);
  }

  createDeletionRequest(
    _tx: TransactionContext,
    profileId: string,
    requestId: string
  ): Promise<DeletionRequestRow> {
    const request: DeletionRequestRow = {
      requestId,
      state: "PENDING",
      createdAt: this.clock.now(),
      resolvedAt: null,
    };
    this.deletions.set(`${profileId}::${requestId}`, request);
    return Promise.resolve(request);
  }

  recordDeletionAlias(
    _tx: TransactionContext,
    profileId: string,
    requestId: string,
    canonicalRequestId: string
  ): Promise<void> {
    this.aliases.set(`${profileId}::${requestId}`, canonicalRequestId);
    return Promise.resolve();
  }
}

function buildPrivacyUseCases() {
  const clock = new FakeClock(NOW);
  const repository = new FakePrivacyRepository(clock);
  const transactions = new FakeTransactionRunner();
  return {
    clock,
    repository,
    overview: new GetPrivacyOverviewUseCase(transactions, repository, clock),
    stopAllSharing: new StopAllSharingUseCase(transactions, repository, clock),
    requestDeletion: new RequestDataDeletionUseCase(transactions, repository),
  };
}

// ── GetPrivacyOverviewUseCase ─────────────────────────────────────────────

describe("GetPrivacyOverviewUseCase", () => {
  it("resolves viewers per audience and deduplicates them across sessions", async () => {
    const { clock, repository, overview } = buildPrivacyUseCases();
    repository.addMember(member(FAMILY_ID, PROFILE_ID, "Owner"));
    repository.addMember(member(FAMILY_ID, "member-a", "Alice"));
    repository.addShare(makeShare({ id: "share-family" }));
    repository.addShare(
      makeShare({
        id: "share-recipients",
        visibilityMode: "RECIPIENTS",
        recipients: ["member-a", "member-removed"],
      })
    );

    const result = await overview.execute(PROFILE_ID);

    expect(result.sessions).toHaveLength(2);
    expect(result.sessions[0].viewers).toEqual([
      { userId: "member-a", displayName: "Alice" },
    ]);
    expect(result.sessions[1].viewers).toEqual([
      { userId: "member-a", displayName: "Alice" },
    ]);
    expect(result.viewers).toEqual([
      { userId: "member-a", displayName: "Alice" },
    ]);
    expect(result.updatedAt).toBe(clock.now().toISOString());
  });

  it("excludes inactive recipients and the sharing Profile", async () => {
    const { repository, overview } = buildPrivacyUseCases();
    repository.addMember(member(FAMILY_ID, PROFILE_ID, "Owner"));
    repository.addMember(member(FAMILY_ID, "member-b", "Bob"));
    repository.addShare(
      makeShare({
        visibilityMode: "RECIPIENTS",
        recipients: [PROFILE_ID, "member-left"],
      })
    );

    const result = await overview.execute(PROFILE_ID);

    expect(result.sessions[0].viewers).toEqual([]);
    expect(result.viewers).toEqual([]);
  });

  it("drops viewers of a Family the owner is no longer an active member of", async () => {
    const { repository, overview } = buildPrivacyUseCases();
    repository.addMember(member(OTHER_FAMILY_ID, "member-c", "Carol"));
    repository.addShare(
      makeShare({ id: "share-stale", familyId: OTHER_FAMILY_ID })
    );

    const result = await overview.execute(PROFILE_ID);

    expect(result.sessions).toHaveLength(1);
    expect(result.sessions[0].viewers).toEqual([]);
  });
});

// ── StopAllSharingUseCase ─────────────────────────────────────────────────

describe("StopAllSharingUseCase", () => {
  it("revokes every active share of the caller at first execution", async () => {
    const { repository, stopAllSharing } = buildPrivacyUseCases();
    repository.addShare(makeShare({ id: "share-001" }));
    repository.addShare(makeShare({ id: "share-002" }));
    repository.addShare(
      makeShare({ id: "other-profile", ownerId: "profile-other" })
    );

    await stopAllSharing.execute(PROFILE_ID, "command-001");

    expect(repository.activeSharesFor(PROFILE_ID)).toEqual([]);
    expect(repository.activeSharesFor("profile-other")).toHaveLength(1);
  });

  it("treats a retried command as a no-op so a later share survives", async () => {
    const { repository, stopAllSharing } = buildPrivacyUseCases();
    repository.addShare(makeShare({ id: "share-001" }));

    await stopAllSharing.execute(PROFILE_ID, "command-001");
    repository.addShare(makeShare({ id: "share-002" }));
    await stopAllSharing.execute(PROFILE_ID, "command-001");

    expect(
      repository.activeSharesFor(PROFILE_ID).map((share) => share.id)
    ).toEqual(["share-002"]);
  });

  it("revokes later shares only when the command ID is new", async () => {
    const { repository, stopAllSharing } = buildPrivacyUseCases();
    repository.addShare(makeShare({ id: "share-001" }));

    await stopAllSharing.execute(PROFILE_ID, "command-001");
    repository.addShare(makeShare({ id: "share-002" }));
    await stopAllSharing.execute(PROFILE_ID, "command-002");

    expect(repository.activeSharesFor(PROFILE_ID)).toEqual([]);
  });
});

// ── RequestDataDeletionUseCase ────────────────────────────────────────────

describe("RequestDataDeletionUseCase", () => {
  it("creates one pending request and aliases retries to it", async () => {
    const { clock, requestDeletion } = buildPrivacyUseCases();

    const first = await requestDeletion.execute(PROFILE_ID, "request-001");
    const retry = await requestDeletion.execute(PROFILE_ID, "request-002");

    expect(first).toEqual({
      requestId: "request-001",
      state: "PENDING",
      createdAt: clock.now().toISOString(),
      resolvedAt: null,
    });
    expect(retry.requestId).toBe("request-001");
    expect(retry.state).toBe("PENDING");
  });

  it("keeps a resolved request addressable and allows a new request", async () => {
    const { clock, repository, requestDeletion } = buildPrivacyUseCases();
    await requestDeletion.execute(PROFILE_ID, "request-001");
    repository.resolveDeletion("request-001");

    const resolved = await requestDeletion.execute(PROFILE_ID, "request-001");
    const fresh = await requestDeletion.execute(PROFILE_ID, "request-002");

    expect(resolved.state).toBe("RESOLVED");
    expect(resolved.resolvedAt).toBe(clock.now().toISOString());
    expect(fresh).toEqual({
      requestId: "request-002",
      state: "PENDING",
      createdAt: clock.now().toISOString(),
      resolvedAt: null,
    });
  });

  it("isolates deletion requests between Profiles", async () => {
    const { requestDeletion } = buildPrivacyUseCases();

    await requestDeletion.execute(PROFILE_ID, "request-001");
    const other = await requestDeletion.execute("profile-other", "request-001");

    expect(other.requestId).toBe("request-001");
    expect(other.state).toBe("PENDING");
  });
});
