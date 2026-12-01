import { Clock } from "../../../shared/clock.js";
import { ValidationError } from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import {
  DeletionRequestRecord,
  MyActiveShare,
  PrivacyRepository,
} from "./privacy.repository.js";
import {
  GetMyPrivacyUseCase,
  MAX_DELETION_REASON,
  RequestDataDeletionUseCase,
} from "./privacy.use-cases.js";

const NOW = new Date("2026-12-01T10:00:00Z");

class FixedClock extends Clock {
  now() {
    return NOW;
  }
}

class CountingIds extends IdGenerator {
  private n = 0;
  next() {
    this.n += 1;
    return `id-${this.n}`;
  }
}

class InMemoryPrivacy extends PrivacyRepository {
  shares: Array<MyActiveShare & { ownerId: string }> = [];
  requests: Array<
    DeletionRequestRecord & { profileId: string; reason: string | null }
  > = [];
  lastNow: Date | null = null;

  listMyActiveShares(profileId: string, now: Date) {
    this.lastNow = now;
    return Promise.resolve(
      this.shares.filter((s) => s.ownerId === profileId && s.expiresAt > now)
    );
  }

  createDeletionRequest(data: {
    id: string;
    profileId: string;
    reason: string | null;
    createdAt: Date;
  }) {
    const pending = this.requests.find(
      (r) => r.profileId === data.profileId && r.status === "PENDING"
    );
    if (pending) return Promise.resolve({ request: pending, created: false });
    const row = {
      id: data.id,
      profileId: data.profileId,
      reason: data.reason,
      status: "PENDING" as const,
      createdAt: data.createdAt,
    };
    this.requests.push(row);
    return Promise.resolve({ request: row, created: true });
  }
}

function share(ownerId: string, shareId: string, expiresAt: Date) {
  return {
    ownerId,
    shareId,
    familyId: "family-1",
    familyName: "Test family",
    visibilityMode: "FAMILY" as const,
    startedAt: new Date("2026-12-01T09:00:00Z"),
    expiresAt,
    viewers: [{ userId: "member-1", displayName: "Member" }],
  };
}

describe("GetMyPrivacyUseCase", () => {
  it("lists only the caller's unexpired shares, using the server clock", async () => {
    const repo = new InMemoryPrivacy();
    repo.shares = [
      share("me", "active", new Date("2026-12-01T10:30:00Z")),
      share("me", "expired", new Date("2026-12-01T09:59:59Z")),
      share("someone-else", "theirs", new Date("2026-12-01T10:30:00Z")),
    ];
    const result = await new GetMyPrivacyUseCase(
      repo,
      new FixedClock()
    ).execute("me");
    expect(result.shares.map((s) => s.shareId)).toEqual(["active"]);
    expect(repo.lastNow).toEqual(NOW);
  });

  it("returns an empty list when the caller shares nothing", async () => {
    const result = await new GetMyPrivacyUseCase(
      new InMemoryPrivacy(),
      new FixedClock()
    ).execute("me");
    expect(result).toEqual({ shares: [] });
  });
});

describe("RequestDataDeletionUseCase", () => {
  const make = (repo = new InMemoryPrivacy()) => ({
    repo,
    useCase: new RequestDataDeletionUseCase(
      repo,
      new FixedClock(),
      new CountingIds()
    ),
  });

  it("stores a pending request with a trimmed reason and deletes nothing", async () => {
    const { repo, useCase } = make();
    const result = await useCase.execute("me", "  please remove my photos  ");
    expect(result.created).toBe(true);
    expect(result.request).toMatchObject({
      id: "id-1",
      status: "PENDING",
      createdAt: NOW,
    });
    expect(repo.requests[0]).toMatchObject({
      profileId: "me",
      reason: "please remove my photos",
    });
  });

  it("stores a blank or missing reason as null", async () => {
    const { repo, useCase } = make();
    await useCase.execute("me", "   ");
    expect(repo.requests[0]?.reason).toBeNull();
  });

  it("returns the pending request instead of a second one", async () => {
    const { repo, useCase } = make();
    const first = await useCase.execute("me", undefined);
    const second = await useCase.execute("me", "again");
    expect(second).toEqual({ request: first.request, created: false });
    expect(repo.requests).toHaveLength(1);
  });

  it("rejects a reason over the limit", async () => {
    const { useCase } = make();
    await expect(
      useCase.execute("me", "x".repeat(MAX_DELETION_REASON + 1))
    ).rejects.toBeInstanceOf(ValidationError);
  });
});
