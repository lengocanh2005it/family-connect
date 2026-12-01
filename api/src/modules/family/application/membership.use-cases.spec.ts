import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import type { FamilyRoomEviction } from "../../realtime/application/hint-publisher.js";
import type { FamilyRole } from "./family-management.repository.js";
import {
  MembershipRevocationRegistry,
  type RevokedMembership,
} from "./membership-revocation.js";
import type { MembershipRepository } from "./membership.repository.js";
import {
  LeaveFamilyUseCase,
  RemoveMemberUseCase,
  TransferOwnershipUseCase,
} from "./membership.use-cases.js";

const FAMILY = "family";
const NOW = new Date("2026-12-01T10:00:00Z");

function setup(roles: Record<string, FamilyRole>) {
  const members = new Map(Object.entries(roles));
  const log: string[] = [];
  const repository: MembershipRepository = {
    async lockActiveMembers(_tx, familyId) {
      log.push("lock");
      if (familyId !== FAMILY) return [];
      return [...members].map(([userId, role]) => ({ userId, role }));
    },
    async setRole(_tx, _familyId, profileId, role) {
      members.set(profileId, role);
    },
    async deactivate(_tx, _familyId, profileId) {
      log.push(`deactivate ${profileId}`);
      members.delete(profileId);
    },
    async revokeInvitesCreatedBy(_tx, _familyId, creatorId) {
      log.push(`revoke own invites ${creatorId}`);
    },
    async revokeOpenInvites(_tx, familyId, at) {
      log.push(`revoke invites ${familyId} ${at.toISOString()}`);
    },
  };
  const committed: (() => void)[] = [];
  const transactions: TransactionRunner = {
    async run(work) {
      const result = await work({});
      log.push("commit");
      for (const callback of committed.splice(0)) callback();
      return result;
    },
    afterCommit: (_tx, callback) => committed.push(callback),
  };
  const revoked: RevokedMembership[] = [];
  const registry = new MembershipRevocationRegistry();
  registry.register({
    async revoke(_tx, membership) {
      log.push(`revoke ${membership.profileId}`);
      revoked.push(membership);
    },
  });
  const eviction: FamilyRoomEviction = {
    evictFromFamily: (profileId, familyId) =>
      log.push(`evict ${profileId} ${familyId}`),
  };
  const clock = { now: () => NOW };
  const deps = [repository, transactions, registry, eviction, clock] as const;
  return {
    members,
    log,
    revoked,
    leave: new LeaveFamilyUseCase(...deps),
    transfer: new TransferOwnershipUseCase(...deps),
    remove: new RemoveMemberUseCase(...deps),
  };
}

describe("LeaveFamilyUseCase", () => {
  it("deactivates a Member, revokes in the transaction and evicts after commit", async () => {
    const { leave, log, members, revoked } = setup({
      owner: "OWNER",
      bao: "MEMBER",
    });
    await leave.execute("bao", FAMILY);
    expect(members.has("bao")).toBe(false);
    expect(revoked).toEqual([
      { familyId: FAMILY, profileId: "bao", revokedAt: NOW },
    ]);
    expect(log).toEqual([
      "lock",
      "deactivate bao",
      "revoke own invites bao",
      "revoke bao",
      "commit",
      `evict bao ${FAMILY}`,
    ]);
  });

  it("refuses an Owner with other active members: transfer first", async () => {
    const { leave, members, log } = setup({ owner: "OWNER", bao: "MEMBER" });
    await expect(leave.execute("owner", FAMILY)).rejects.toMatchObject({
      code: "OWNER_TRANSFER_REQUIRED",
    });
    expect(members.get("owner")).toBe("OWNER");
    expect(log).not.toContain(`evict owner ${FAMILY}`);
  });

  it("dissolves the Family when its last member, the Owner, leaves", async () => {
    const { leave, members, revoked } = setup({ owner: "OWNER" });
    await leave.execute("owner", FAMILY);
    expect(members.size).toBe(0);
    expect(revoked).toHaveLength(1);
  });

  it("revokes the open invites of a dissolved Family, so nobody can join it later", async () => {
    const { leave, log } = setup({ owner: "OWNER" });
    await leave.execute("owner", FAMILY);
    expect(log).toContain(`revoke invites ${FAMILY} ${NOW.toISOString()}`);
    expect(
      log.indexOf(`revoke invites ${FAMILY} ${NOW.toISOString()}`)
    ).toBeLessThan(log.indexOf("commit"));
  });

  it("keeps the other members' invites when the Family still has members", async () => {
    const { leave, log } = setup({ owner: "OWNER", bao: "MEMBER" });
    await leave.execute("bao", FAMILY);
    expect(log.filter((entry) => entry.startsWith("revoke invites"))).toEqual(
      []
    );
    expect(log).toContain("revoke own invites bao");
  });

  it("answers 404 for an outsider or a missing Family", async () => {
    const { leave } = setup({ owner: "OWNER" });
    await expect(leave.execute("stranger", FAMILY)).rejects.toMatchObject({
      code: "NOT_FOUND",
    });
    await expect(leave.execute("owner", "elsewhere")).rejects.toMatchObject({
      code: "NOT_FOUND",
    });
  });
});

describe("TransferOwnershipUseCase", () => {
  it("swaps roles so exactly one Owner remains, and evicts nobody", async () => {
    const { transfer, members, revoked, log } = setup({
      owner: "OWNER",
      bao: "MEMBER",
    });
    await transfer.execute("owner", FAMILY, "bao");
    expect(Object.fromEntries(members)).toEqual({
      owner: "MEMBER",
      bao: "OWNER",
    });
    expect(revoked).toEqual([]);
    expect(log.filter((entry) => entry.startsWith("evict"))).toEqual([]);
  });

  it("revokes the old Owner's invites in the transfer transaction", async () => {
    const { transfer, log } = setup({ owner: "OWNER", bao: "MEMBER" });
    await transfer.execute("owner", FAMILY, "bao");
    expect(log).toEqual(["lock", "revoke own invites owner", "commit"]);
  });

  it("lets only the Owner transfer (403), and a second transfer by the old Owner fails", async () => {
    const { transfer } = setup({ owner: "OWNER", bao: "MEMBER", an: "MEMBER" });
    await expect(transfer.execute("bao", FAMILY, "an")).rejects.toMatchObject({
      code: "FORBIDDEN",
    });
    await transfer.execute("owner", FAMILY, "bao");
    await expect(transfer.execute("owner", FAMILY, "an")).rejects.toMatchObject(
      { code: "FORBIDDEN" }
    );
  });

  it("answers 404 for an inactive target or an outsider caller, 400 for self", async () => {
    const { transfer } = setup({ owner: "OWNER", bao: "MEMBER" });
    await expect(
      transfer.execute("owner", FAMILY, "stranger")
    ).rejects.toMatchObject({ code: "NOT_FOUND" });
    await expect(
      transfer.execute("stranger", FAMILY, "bao")
    ).rejects.toMatchObject({ code: "NOT_FOUND" });
    await expect(
      transfer.execute("owner", FAMILY, "owner")
    ).rejects.toMatchObject({ code: "VALIDATION_FAILED" });
  });
});

describe("RemoveMemberUseCase", () => {
  it("deactivates the Member, revokes and evicts them after commit", async () => {
    const { remove, members, revoked, log } = setup({
      owner: "OWNER",
      bao: "MEMBER",
    });
    await remove.execute("owner", FAMILY, "bao");
    expect(members.has("bao")).toBe(false);
    expect(revoked.map(({ profileId }) => profileId)).toEqual(["bao"]);
    expect(log).toContain("revoke own invites bao");
    expect(log.slice(-2)).toEqual(["commit", `evict bao ${FAMILY}`]);
  });

  it("lets only the Owner remove (403), and hides outsiders and missing targets (404)", async () => {
    const { remove, members } = setup({
      owner: "OWNER",
      bao: "MEMBER",
      an: "MEMBER",
    });
    await expect(remove.execute("bao", FAMILY, "an")).rejects.toMatchObject({
      code: "FORBIDDEN",
    });
    await expect(
      remove.execute("stranger", FAMILY, "an")
    ).rejects.toMatchObject({ code: "NOT_FOUND" });
    await expect(
      remove.execute("owner", FAMILY, "stranger")
    ).rejects.toMatchObject({ code: "NOT_FOUND" });
    await expect(
      remove.execute("owner", FAMILY, "owner")
    ).rejects.toMatchObject({ code: "VALIDATION_FAILED" });
    expect(members.size).toBe(3);
  });
});
