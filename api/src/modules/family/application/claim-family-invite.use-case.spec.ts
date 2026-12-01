import type { Clock } from "../../../shared/clock.js";
import type {
  TransactionContext,
  TransactionRunner,
} from "../../../shared/transaction-runner.js";
import type {
  NotificationPort,
  NotifyCommand,
} from "../../notifications/application/notification.port.js";
import { ClaimFamilyInviteUseCase } from "./claim-family-invite.use-case.js";
import { hashInviteToken } from "./family-invite-token.js";
import { membershipEntityId } from "./membership-entity-id.js";
import type {
  ClaimableInvite,
  FamilyInviteRepository,
} from "./family-invite.repository.js";
import type { FamilyRole } from "./family-management.repository.js";

const now = new Date("2026-12-01T10:00:00Z");
const token = "0123456789ABCDEF";
const family = { id: "family", name: "Family" };
const unavailable = { code: "INVITE_UNAVAILABLE" };

function setup(overrides: Partial<ClaimableInvite> = {}) {
  const invite: ClaimableInvite = {
    id: "invite",
    family,
    expiresAt: new Date(now.getTime() + 60_000),
    usedAt: null,
    revokedAt: null,
    ...overrides,
  };
  const roles = new Map<string, FamilyRole>();
  const repository: FamilyInviteRepository = {
    lockActiveMemberRole: async (_tx, _familyId, profileId) =>
      roles.get(profileId) ?? null,
    insertInvite: async () => "invite",
    revokeInvite: async () => true,
    lockInviteByHash: async (_tx, hash) =>
      hash === hashInviteToken(token) ? { ...invite } : null,
    joinAsMember: async (_tx, _familyId, profileId) => {
      if (roles.has(profileId)) return false;
      roles.set(profileId, "MEMBER");
      return true;
    },
    markInviteUsed: async (_tx, _id, usedAt) => {
      invite.usedAt = usedAt;
    },
  };
  const transactions: TransactionRunner = {
    run: (work) => work({}),
    afterCommit: (_transaction, callback) => callback(),
  };
  const clock: Clock = { now: () => now };
  const notified: { command: NotifyCommand; tx?: TransactionContext }[] = [];
  const notifications: NotificationPort = {
    notify: async (command, tx) => {
      notified.push({ command, tx });
    },
    conversationOpened: async () => {},
    entityDeleted: async () => {},
  };
  return {
    invite,
    roles,
    notified,
    claim: new ClaimFamilyInviteUseCase(
      repository,
      transactions,
      clock,
      notifications
    ),
  };
}

it("joins once, consumes the invite and replays for the same user", async () => {
  const { claim, invite } = setup();
  await expect(claim.execute("user", token)).resolves.toEqual({
    family: { ...family, role: "MEMBER" },
    joined: true,
  });
  expect(invite.usedAt).toEqual(now);
  await expect(claim.execute("user", token)).resolves.toEqual({
    family: { ...family, role: "MEMBER" },
    joined: false,
  });
  await expect(claim.execute("other", token)).rejects.toMatchObject(
    unavailable
  );
});

it.each([" o-l23 4567 89ab-cdef ", "OI23456789abcdef"])(
  "normalizes case, hyphens, spaces and look-alikes in %p",
  async (typed) => {
    const { claim } = setup();
    await expect(claim.execute("user", typed)).resolves.toMatchObject({
      joined: true,
    });
  }
);

it.each([
  ["expired", { expiresAt: now }],
  ["used", { usedAt: now }],
  ["revoked", { revokedAt: now }],
])("refuses a %s invite with the generic error", async (_, overrides) => {
  const { claim, roles } = setup(overrides);
  await expect(claim.execute("user", token)).rejects.toMatchObject(unavailable);
  expect(roles.size).toBe(0);
});

it("refuses an unknown token with the same error", async () => {
  const { claim } = setup();
  await expect(claim.execute("user", "ZZZZZZZZZZZZZZZZ")).rejects.toMatchObject(
    unavailable
  );
});

it("returns the current role without consuming the invite for an active member", async () => {
  const { claim, invite, roles } = setup({ expiresAt: now });
  roles.set("owner", "OWNER");
  await expect(claim.execute("owner", token)).resolves.toEqual({
    family: { ...family, role: "OWNER" },
    joined: false,
  });
  expect(invite.usedAt).toBeNull();
});

it.each([undefined, null, 42, "", "TOO-SHORT", "0123456789ABCDEU"])(
  "rejects malformed input %p as a validation failure",
  async (input) => {
    const { claim } = setup();
    await expect(claim.execute("user", input)).rejects.toMatchObject({
      code: "VALIDATION_FAILED",
    });
  }
);

it("tells the family a member joined, inside the claim transaction, once", async () => {
  const { claim, notified } = setup();
  await claim.execute("user", token);
  await claim.execute("user", token);
  expect(notified).toEqual([
    {
      command: {
        type: "MEMBER_JOINED",
        familyId: "family",
        actorId: "user",
        entityId: membershipEntityId("family", "user"),
        parentId: "family",
        occurredAt: now,
      },
      tx: {},
    },
  ]);
});

it("does not notify when an active member claims again", async () => {
  const { claim, notified, roles } = setup();
  roles.set("owner", "OWNER");
  await claim.execute("owner", token);
  expect(notified).toEqual([]);
});

it("scopes the MEMBER_JOINED entity to the family, so one person joining two families is two events", () => {
  const first = membershipEntityId("family-1", "user");
  expect(first).toMatch(/^[0-9a-f-]{36}$/);
  expect(membershipEntityId("family-1", "user")).toBe(first);
  expect(membershipEntityId("family-2", "user")).not.toBe(first);
  expect(membershipEntityId("family-1", "other")).not.toBe(first);
});
