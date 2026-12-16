import { jest } from "@jest/globals";
import type { Clock } from "../../../shared/clock.js";
import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import type { HintPublisher } from "../../realtime/application/hint-publisher.js";
import type {
  NotificationPort,
  NotifiedRecipient,
} from "../../notifications/application/notification.port.js";
import { ClaimFamilyInviteUseCase } from "./claim-family-invite.use-case.js";
import { MembershipReactivationPort } from "./membership-reactivation.port.js";
import type {
  FamilyInviteForClaim,
  FamilyInviteRepository,
} from "./family-invite.repository.js";

const familyId = "11111111-1111-4111-8111-111111111111";
const profileId = "22222222-2222-4222-8222-222222222222";
const notificationId = "33333333-3333-4333-8333-333333333333";

const invite: FamilyInviteForClaim = {
  id: "invite",
  familyId,
  createdBy: "owner-b",
  claimedBy: null,
  expiresAt: new Date("2099-01-01T00:00:00Z"),
  revokedAt: null,
  usedAt: null,
};

type Setup = {
  existing?: FamilyInviteForClaim;
  membership?: {
    role: "OWNER" | "MEMBER";
    status: "ACTIVE" | "INACTIVE";
  } | null;
};

function setup({ existing = invite, membership = null }: Setup = {}) {
  const repository: FamilyInviteRepository = {
    async lockProfile() {},
    async findActiveMembershipFamilyId() {
      return null;
    },
    async lockActiveMemberRole() {
      return "OWNER";
    },
    async insertInvite() {},
    async findInviteFamilyId() {
      return familyId;
    },
    async lockFamilyForClaim() {
      return true;
    },
    async lockInviteForClaim() {
      return existing;
    },
    async readClaimFamily() {
      return { id: familyId, name: "Family B" };
    },
    async readClaimMembership() {
      return membership;
    },
    async insertClaimMembership() {
      return true;
    },
    async markInviteUsed() {},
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
  const clock: Clock = { now: () => new Date("2026-12-05T00:00:00Z") };
  const reactivation = new (class extends MembershipReactivationPort {
    async reactivate() {}
  })();
  const notified: NotifiedRecipient[] = [
    { recipientId: "44444444-4444-4444-8444-444444444444", notificationId },
  ];
  const notifications = {
    notify: jest.fn<NotificationPort["notify"]>(async () => notified),
    conversationRead: jest.fn<NotificationPort["conversationRead"]>(),
    entityDeleted: jest.fn<NotificationPort["entityDeleted"]>(),
  };
  const hints = {
    publishToFamily: jest.fn<HintPublisher["publishToFamily"]>(),
    publishToConversation: jest.fn<HintPublisher["publishToConversation"]>(),
    publishToProfiles: jest.fn<HintPublisher["publishToProfiles"]>(),
  };
  const useCase = new ClaimFamilyInviteUseCase(
    repository,
    reactivation,
    transactions,
    clock,
    notifications,
    hints
  );
  return { useCase, notifications, hints };
}

it("announces a new member after the claim commits", async () => {
  const { useCase, notifications, hints } = setup();

  await expect(
    useCase.execute(profileId, "0123456789ABCDEF")
  ).resolves.toMatchObject({
    joined: true,
  });

  expect(notifications.notify).toHaveBeenCalledWith({
    type: "MEMBER_JOINED",
    familyId,
    actorId: profileId,
    entityId: profileId,
    occurredAt: new Date("2026-12-05T00:00:00Z"),
  });
  expect(hints.publishToProfiles).toHaveBeenCalledWith(
    ["44444444-4444-4444-8444-444444444444"],
    {
      type: "notification.created",
      notificationId,
      occurredAt: new Date("2026-12-05T00:00:00Z"),
    }
  );
});

it("announces nothing on an idempotent replay of the same claim", async () => {
  const usedInvite = { ...invite, usedAt: new Date(), claimedBy: profileId };
  const { useCase, notifications, hints } = setup({
    existing: usedInvite,
    membership: { role: "MEMBER", status: "ACTIVE" },
  });

  await expect(
    useCase.execute(profileId, "0123456789ABCDEF")
  ).resolves.toMatchObject({
    joined: false,
  });

  expect(notifications.notify).not.toHaveBeenCalled();
  expect(hints.publishToProfiles).not.toHaveBeenCalled();
});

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
  const notifications = {
    notify: jest.fn<NotificationPort["notify"]>(),
    conversationRead: jest.fn<NotificationPort["conversationRead"]>(),
    entityDeleted: jest.fn<NotificationPort["entityDeleted"]>(),
  };
  const hints = {
    publishToFamily: jest.fn<HintPublisher["publishToFamily"]>(),
    publishToConversation: jest.fn<HintPublisher["publishToConversation"]>(),
    publishToProfiles: jest.fn<HintPublisher["publishToProfiles"]>(),
  };
  const useCase = new ClaimFamilyInviteUseCase(
    repository,
    reactivation,
    transactions,
    clock,
    notifications,
    hints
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
