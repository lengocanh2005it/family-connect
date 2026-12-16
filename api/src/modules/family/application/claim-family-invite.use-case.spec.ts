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
const recipientId = "44444444-4444-4444-8444-444444444444";
const notificationId = "33333333-3333-4333-8333-333333333333";
const now = new Date("2026-12-05T00:00:00Z");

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
  activeFamilyId?: string | null;
  notify?: NotificationPort["notify"];
  events?: string[];
};

function setup({
  existing = invite,
  membership = null,
  activeFamilyId = null,
  notify,
  events = [],
}: Setup = {}) {
  const repository: FamilyInviteRepository = {
    async lockProfile() {
      events.push("profile");
    },
    async findActiveMembershipFamilyId() {
      return activeFamilyId;
    },
    async lockActiveMemberRole() {
      return "OWNER";
    },
    async insertInvite() {},
    async findInviteFamilyId() {
      events.push("discover");
      return familyId;
    },
    async lockFamilyForClaim() {
      events.push("family");
      return true;
    },
    async lockInviteForClaim() {
      events.push("invite");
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
      const result = await work({});
      events.push("committed");
      return result;
    },
  };
  const clock: Clock = { now: () => now };
  const reactivation = new (class extends MembershipReactivationPort {
    async reactivate() {}
  })();
  const notified: NotifiedRecipient[] = [{ recipientId, notificationId }];
  const notifications = {
    notify: jest.fn<NotificationPort["notify"]>(
      notify ?? (async () => notified)
    ),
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
  return { useCase, notifications, hints, events };
}

it("writes the member-joined row in the claim transaction and hints after it", async () => {
  const events: string[] = [];
  const { useCase, notifications, hints } = setup({
    events,
    notify: async () => {
      events.push("notify");
      return [{ recipientId, notificationId }];
    },
  });

  await useCase.execute(profileId, "0123456789ABCDEF");

  expect(events).toEqual([
    "discover",
    "family",
    "profile",
    "invite",
    "notify",
    "committed",
  ]);
  expect(notifications.notify).toHaveBeenCalledWith(
    {
      type: "MEMBER_JOINED",
      familyId,
      actorId: profileId,
      entityId: profileId,
      dedupKeySuffix: invite.id,
      occurredAt: now,
    },
    expect.anything()
  );
  expect(hints.publishToProfiles).toHaveBeenCalledWith([recipientId], {
    type: "notification.created",
    notificationId,
    occurredAt: now,
  });
});

it("announces nothing on an idempotent replay of the same claim", async () => {
  const usedInvite = { ...invite, usedAt: new Date(), claimedBy: profileId };
  const { useCase, notifications, hints } = setup({
    existing: usedInvite,
    membership: { role: "MEMBER", status: "ACTIVE" },
  });

  await expect(
    useCase.execute(profileId, "0123456789ABCDEF")
  ).resolves.toMatchObject({ joined: false });

  expect(notifications.notify).not.toHaveBeenCalled();
  expect(hints.publishToProfiles).not.toHaveBeenCalled();
});

it("announces a rejoin the same way as a first join", async () => {
  const { useCase, notifications } = setup({
    membership: { role: "MEMBER", status: "INACTIVE" },
  });

  await expect(
    useCase.execute(profileId, "0123456789ABCDEF")
  ).resolves.toMatchObject({ joined: true });

  expect(notifications.notify).toHaveBeenCalledWith(
    expect.objectContaining({ type: "MEMBER_JOINED", entityId: profileId }),
    expect.anything()
  );
});

it("still joins when publishing the hint fails", async () => {
  const { useCase, hints } = setup();
  hints.publishToProfiles.mockRejectedValueOnce(new Error("socket down"));

  await expect(
    useCase.execute(profileId, "0123456789ABCDEF")
  ).resolves.toMatchObject({ joined: true });
});

it("refuses another Family before inserting membership or consuming the invite", async () => {
  const events: string[] = [];
  const { useCase, notifications } = setup({
    activeFamilyId: "family-a",
    events,
  });

  await expect(
    useCase.execute("profile-a", "0123456789ABCDEF")
  ).rejects.toMatchObject({
    code: "ALREADY_IN_FAMILY",
    message: "Already belongs to a Family",
  });
  expect(notifications.notify).not.toHaveBeenCalled();
  // Family-first global lock order (#30 review): discover, family, profile, invite.
  expect(events).toEqual(["discover", "family", "profile", "invite"]);
});
