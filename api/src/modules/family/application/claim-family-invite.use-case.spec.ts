import type { Clock } from "../../../shared/clock.js";
import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import { ClaimFamilyInviteUseCase } from "./claim-family-invite.use-case.js";
import { MembershipReactivationPort } from "./membership-reactivation.port.js";
import type {
  FamilyInviteForClaim,
  FamilyInviteRepository,
} from "./family-invite.repository.js";

const invite: FamilyInviteForClaim = {
  id: "invite",
  familyId: "family-b",
  createdBy: "owner-b",
  claimedBy: null,
  expiresAt: new Date("2099-01-01T00:00:00Z"),
  revokedAt: null,
  usedAt: null,
};

it("refuses another Family before inserting membership or consuming the invite", async () => {
  let inserted = false;
  let markedUsed = false;
  const lockOrder: string[] = [];
  const repository: FamilyInviteRepository = {
    async lockProfile() {
      lockOrder.push("profile");
    },
    async findActiveMembershipFamilyId() {
      return "family-a";
    },
    async lockActiveMemberRole() {
      return "OWNER";
    },
    async insertInvite() {},
    async findInviteFamilyId() {
      lockOrder.push("discover");
      return invite.familyId;
    },
    async lockFamilyForClaim() {
      lockOrder.push("family");
      return true;
    },
    async lockInviteForClaim() {
      lockOrder.push("invite");
      return invite;
    },
    async readClaimFamily() {
      return { id: invite.familyId, name: "Family B" };
    },
    async readClaimMembership() {
      return null;
    },
    async insertClaimMembership() {
      inserted = true;
      return true;
    },
    async markInviteUsed() {
      markedUsed = true;
    },
    async readInviteForPreview() {
      return null;
    },
    async listOutstandingInvites() {
      return [];
    },
    async lockInviteById() {
      return null;
    },
    async markInviteRevoked() {},
  };
  const transactions: TransactionRunner = {
    async run(work) {
      return work({});
    },
  };
  const clock: Clock = {
    now: () => new Date("2026-12-05T00:00:00Z"),
  };
  const reactivation = new (class extends MembershipReactivationPort {
    async reactivate() {}
  })();
  const useCase = new ClaimFamilyInviteUseCase(
    repository,
    reactivation,
    transactions,
    clock
  );

  await expect(
    useCase.execute("profile-a", "0123456789ABCDEF")
  ).rejects.toMatchObject({
    code: "ALREADY_IN_FAMILY",
    message: "Already belongs to a Family",
  });
  expect(inserted).toBe(false);
  expect(markedUsed).toBe(false);
  // Family-first global lock order (#30 review): discover, family, profile, invite.
  expect(lockOrder).toEqual(["discover", "family", "profile", "invite"]);
});
