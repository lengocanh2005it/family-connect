import type { Clock } from "../../../shared/clock.js";
import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import type { FamilyInviteRepository } from "./family-invite.repository.js";
import type { FamilyRole } from "./family-management.repository.js";
import { RevokeFamilyInviteUseCase } from "./revoke-family-invite.use-case.js";

const now = new Date("2026-12-01T10:00:00Z");

function setup() {
  const roles = new Map<string, FamilyRole>([
    ["owner", "OWNER"],
    ["member", "MEMBER"],
  ]);
  const revoked: string[] = [];
  const repository = {
    lockActiveMemberRole: async (_tx, familyId, profileId) =>
      familyId === "family" ? (roles.get(profileId) ?? null) : null,
    revokeInvite: async (_tx, familyId, inviteId) => {
      if (familyId !== "family" || inviteId !== "invite") return false;
      revoked.push(inviteId);
      return true;
    },
  } as Pick<
    FamilyInviteRepository,
    "lockActiveMemberRole" | "revokeInvite"
  > as FamilyInviteRepository;
  const transactions: TransactionRunner = {
    run: (work) => work({}),
    afterCommit: (_transaction, callback) => callback(),
  };
  const clock: Clock = { now: () => now };
  const access = new FamilyAccessPolicy({
    findForActiveMember: async () => null,
  });
  return {
    revoked,
    revoke: new RevokeFamilyInviteUseCase(
      repository,
      transactions,
      access,
      clock
    ),
  };
}

it("lets the Owner revoke an invite of their Family", async () => {
  const { revoke, revoked } = setup();
  await expect(
    revoke.execute("owner", "family", "invite")
  ).resolves.toBeUndefined();
  expect(revoked).toEqual(["invite"]);
});

it("refuses a Member with 403 and an outsider or unknown invite with 404", async () => {
  const { revoke, revoked } = setup();
  await expect(
    revoke.execute("member", "family", "invite")
  ).rejects.toMatchObject({ code: "FORBIDDEN" });
  await expect(
    revoke.execute("outsider", "family", "invite")
  ).rejects.toMatchObject({ code: "NOT_FOUND" });
  await expect(
    revoke.execute("owner", "family", "other")
  ).rejects.toMatchObject({ code: "NOT_FOUND" });
  expect(revoked).toEqual([]);
});
