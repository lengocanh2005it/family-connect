import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import {
  FamilyLifecycleRepository,
  type LifecycleCommandRecord,
  type MembershipRecord,
  type NewCleanupTask,
} from "./family-lifecycle.repository.js";
import {
  DissolveFamilyUseCase,
  LeaveFamilyUseCase,
  RemoveFamilyMemberUseCase,
} from "./family-lifecycle.use-cases.js";
import { MembershipRevocationPort } from "./membership-revocation.port.js";

type Membership = MembershipRecord;

class FakeLifecycleRepository extends FamilyLifecycleRepository {
  families = new Set<string>(["family"]);
  memberships = new Map<string, Membership>();
  commands = new Map<string, LifecycleCommandRecord>();
  tasks: NewCleanupTask[] = [];
  mediaPaths: string[] = [];
  lockedProfiles: string[] = [];

  setMember(familyId: string, userId: string, value: Membership) {
    this.memberships.set(`${familyId}/${userId}`, value);
  }
  getMember(familyId: string, userId: string) {
    return this.memberships.get(`${familyId}/${userId}`);
  }
  snapshot() {
    return {
      families: new Set(this.families),
      memberships: new Map(
        [...this.memberships].map(([k, v]) => [k, { ...v }])
      ),
      commands: new Map(this.commands),
      tasks: [...this.tasks],
    };
  }
  restore(snap: ReturnType<FakeLifecycleRepository["snapshot"]>) {
    this.families = snap.families;
    this.memberships = snap.memberships;
    this.commands = snap.commands;
    this.tasks = snap.tasks;
  }

  async lockFamily(_tx: never, familyId: string) {
    return this.families.has(familyId);
  }
  async lockProfiles(_tx: never, profileIds: string[]) {
    this.lockedProfiles = [...new Set(profileIds)].sort();
  }
  async findCommand(_tx: never, profileId: string, requestId: string) {
    return this.commands.get(`${profileId}/${requestId}`) ?? null;
  }
  async insertCommand(
    _tx: never,
    command: {
      profileId: string;
      requestId: string;
      action: "LEAVE" | "DISSOLVE" | "REMOVE";
      familyId: string;
      transferToUserId: string | null;
    }
  ) {
    this.commands.set(`${command.profileId}/${command.requestId}`, {
      action: command.action,
      familyId: command.familyId,
      transferToUserId: command.transferToUserId,
    });
  }
  async findMembership(_tx: never, familyId: string, profileId: string) {
    const row = this.memberships.get(`${familyId}/${profileId}`);
    return row ? { ...row } : null;
  }
  async setMembershipInactive(_tx: never, familyId: string, profileId: string) {
    const row = this.getMember(familyId, profileId);
    if (row) row.status = "INACTIVE";
  }
  async promoteToOwner(_tx: never, familyId: string, profileId: string) {
    const row = this.getMember(familyId, profileId);
    if (row) row.role = "OWNER";
  }
  async collectDissolveData(_tx: never, familyId: string) {
    return {
      mediaPaths: [...this.mediaPaths],
      activeMemberIds: [...this.memberships.entries()]
        .filter(
          ([key, value]) =>
            key.startsWith(`${familyId}/`) && value.status === "ACTIVE"
        )
        .map(([key]) => key.slice(familyId.length + 1)),
    };
  }
  async deleteFamily(_tx: never, familyId: string) {
    this.families.delete(familyId);
  }
  async createCleanupTasks(_tx: never, tasks: NewCleanupTask[]) {
    this.tasks.push(...tasks);
  }
  async findDueCleanupTasks() {
    return [];
  }
  async completeCleanupTask() {}
  async rescheduleCleanupTask() {}
}

function setup() {
  const repo = new FakeLifecycleRepository();
  repo.setMember("family", "owner", { role: "OWNER", status: "ACTIVE" });
  repo.setMember("family", "member", { role: "MEMBER", status: "ACTIVE" });
  repo.setMember("family", "member2", { role: "MEMBER", status: "ACTIVE" });
  repo.families.add("other");
  repo.setMember("other", "outsider", { role: "OWNER", status: "ACTIVE" });

  const revoked: string[] = [];
  let revokeFails = false;
  const revocation = new (class extends MembershipRevocationPort {
    async revoke(_tx: never, _familyId: string, profileId: string) {
      if (revokeFails) throw new Error("revocation failed");
      revoked.push(profileId);
    }
  })();

  const transactions: TransactionRunner = {
    async run(work) {
      const snap = repo.snapshot();
      try {
        return await work({} as never);
      } catch (error) {
        repo.restore(snap);
        throw error;
      }
    },
  };
  const clock = { now: () => new Date("2026-12-09T00:00:00Z") };

  return {
    repo,
    revoked,
    failRevocation: () => {
      revokeFails = true;
    },
    leave: new LeaveFamilyUseCase(repo, transactions, revocation, clock),
    dissolve: new DissolveFamilyUseCase(repo, transactions),
    remove: new RemoveFamilyMemberUseCase(
      repo,
      transactions,
      revocation,
      clock
    ),
  };
}

const req = (suffix = "") => `request-${suffix || "1"}`;

it("member leaves without transfer and revocation runs once", async () => {
  const { leave, repo, revoked } = setup();
  await leave.execute({
    profileId: "member",
    familyId: "family",
    requestId: req(),
  });
  expect(repo.getMember("family", "member")?.status).toBe("INACTIVE");
  expect(revoked).toEqual(["member"]);
  expect(repo.tasks).toHaveLength(1);
  expect(repo.tasks[0]?.kind).toBe("REALTIME_EVICT");

  // Same-request replay succeeds without repeating revocation.
  await leave.execute({
    profileId: "member",
    familyId: "family",
    requestId: req(),
  });
  expect(revoked).toEqual(["member"]);

  // A new request against the inactive membership is a protected 404.
  await expect(
    leave.execute({
      profileId: "member",
      familyId: "family",
      requestId: req("2"),
    })
  ).rejects.toMatchObject({ code: "NOT_FOUND" });

  // Reusing the request ID with a different payload conflicts.
  await expect(
    leave.execute({
      profileId: "member",
      familyId: "other",
      requestId: req(),
    })
  ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });
});

it("member supplying transferToUserId gets 400 INVALID_OWNER_TRANSFER and nothing changes", async () => {
  const { leave, repo, revoked } = setup();
  await expect(
    leave.execute({
      profileId: "member",
      familyId: "family",
      requestId: req(),
      transferToUserId: "member2",
    })
  ).rejects.toMatchObject({ code: "INVALID_OWNER_TRANSFER" });
  expect(repo.getMember("family", "member")?.status).toBe("ACTIVE");
  expect(revoked).toEqual([]);
  expect(repo.commands.size).toBe(0);
});

it("owner transfer-and-leave promotes the target and deactivates the owner atomically", async () => {
  const { leave, repo, revoked } = setup();
  await leave.execute({
    profileId: "owner",
    familyId: "family",
    requestId: req(),
    transferToUserId: "member",
  });
  expect(repo.getMember("family", "member")).toEqual({
    role: "OWNER",
    status: "ACTIVE",
  });
  expect(repo.getMember("family", "owner")?.status).toBe("INACTIVE");
  expect(revoked).toEqual(["owner"]);

  await leave.execute({
    profileId: "owner",
    familyId: "family",
    requestId: req(),
    transferToUserId: "member",
  });
  expect(revoked).toEqual(["owner"]);

  await expect(
    leave.execute({
      profileId: "owner",
      familyId: "family",
      requestId: req(),
      transferToUserId: "member2",
    })
  ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });
});

it.each([
  ["no target", undefined],
  ["self target", "owner"],
  ["inactive target", "inactive-member"],
  ["unknown target", "ghost"],
])(
  "owner leave with %s returns OWNER_MUST_TRANSFER_OR_DISSOLVE",
  async (_label, target) => {
    const { leave, repo } = setup();
    repo.setMember("family", "inactive-member", {
      role: "MEMBER",
      status: "INACTIVE",
    });
    await expect(
      leave.execute({
        profileId: "owner",
        familyId: "family",
        requestId: req(),
        transferToUserId: target as string | undefined,
      })
    ).rejects.toMatchObject({ code: "OWNER_MUST_TRANSFER_OR_DISSOLVE" });
    expect(repo.getMember("family", "owner")?.status).toBe("ACTIVE");
  }
);

it("outsider leave is the protected 404, never a transfer error", async () => {
  const { leave } = setup();
  await expect(
    leave.execute({
      profileId: "outsider",
      familyId: "family",
      requestId: req(),
      transferToUserId: "member",
    })
  ).rejects.toMatchObject({ code: "NOT_FOUND" });
});

it("revocation failure rolls back membership, command and tasks", async () => {
  const { leave, repo, failRevocation } = setup();
  failRevocation();
  await expect(
    leave.execute({
      profileId: "owner",
      familyId: "family",
      requestId: req(),
      transferToUserId: "member",
    })
  ).rejects.toThrow("revocation failed");
  expect(repo.getMember("family", "owner")).toEqual({
    role: "OWNER",
    status: "ACTIVE",
  });
  expect(repo.getMember("family", "member")?.role).toBe("MEMBER");
  expect(repo.commands.size).toBe(0);
  expect(repo.tasks).toHaveLength(0);
});

it("owner dissolves, replay after deletion succeeds, member is forbidden, outsider is 404", async () => {
  const { dissolve, repo } = setup();
  repo.mediaPaths = ["a.jpg", "b.jpg"];
  await dissolve.execute({
    profileId: "owner",
    familyId: "family",
    requestId: req(),
  });
  expect(repo.lockedProfiles).toEqual(["member", "member2", "owner"]);
  expect(repo.families.has("family")).toBe(false);
  expect(repo.tasks.filter((t) => t.kind === "MEDIA_DELETE")).toHaveLength(2);
  expect(repo.tasks.filter((t) => t.kind === "REALTIME_EVICT")).toHaveLength(3);

  await dissolve.execute({
    profileId: "owner",
    familyId: "family",
    requestId: req(),
  });

  // Same request ID against a different family conflicts even after dissolution.
  await expect(
    dissolve.execute({
      profileId: "owner",
      familyId: "other",
      requestId: req(),
    })
  ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });

  const second = setup();
  await expect(
    second.dissolve.execute({
      profileId: "member",
      familyId: "family",
      requestId: req(),
    })
  ).rejects.toMatchObject({ code: "FORBIDDEN" });
  await expect(
    second.dissolve.execute({
      profileId: "outsider",
      familyId: "family",
      requestId: req(),
    })
  ).rejects.toMatchObject({ code: "NOT_FOUND" });
});

it("owner removes an active member; role and target guards hold", async () => {
  const { remove, repo, revoked } = setup();
  await remove.execute({
    profileId: "owner",
    familyId: "family",
    targetUserId: "member",
    requestId: req(),
  });
  expect(repo.getMember("family", "member")?.status).toBe("INACTIVE");
  expect(revoked).toEqual(["member"]);
  expect(repo.tasks[0]?.dedupKey).toBe(
    "realtime:remove:family:member:request-1"
  );

  // Same-request replay succeeds without repeating revocation.
  await remove.execute({
    profileId: "owner",
    familyId: "family",
    targetUserId: "member",
    requestId: req(),
  });
  expect(revoked).toEqual(["member"]);

  // Same request ID with a different target conflicts.
  await expect(
    remove.execute({
      profileId: "owner",
      familyId: "family",
      targetUserId: "member2",
      requestId: req(),
    })
  ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });

  // A new request against the now-inactive target is the protected 404.
  await expect(
    remove.execute({
      profileId: "owner",
      familyId: "family",
      targetUserId: "member",
      requestId: req("2"),
    })
  ).rejects.toMatchObject({ code: "NOT_FOUND" });

  await expect(
    remove.execute({
      profileId: "owner",
      familyId: "family",
      targetUserId: "owner",
      requestId: req("3"),
    })
  ).rejects.toMatchObject({ code: "INVALID_MEMBER_REMOVAL" });

  const second = setup();
  await expect(
    second.remove.execute({
      profileId: "member",
      familyId: "family",
      targetUserId: "member2",
      requestId: req(),
    })
  ).rejects.toMatchObject({ code: "FORBIDDEN" });
  await expect(
    second.remove.execute({
      profileId: "outsider",
      familyId: "family",
      targetUserId: "member",
      requestId: req(),
    })
  ).rejects.toMatchObject({ code: "NOT_FOUND" });

  // A request ID spent on REMOVE cannot be replayed as LEAVE.
  const third = setup();
  await third.remove.execute({
    profileId: "owner",
    familyId: "family",
    targetUserId: "member",
    requestId: req(),
  });
  await expect(
    third.leave.execute({
      profileId: "owner",
      familyId: "family",
      requestId: req(),
      transferToUserId: "member2",
    })
  ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });
});
