import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import type {
  CreateFamilyCommand,
  FamilyManagementRepository,
  FamilyRosterMember,
} from "./family-management.repository.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "./family-management.use-cases.js";

const command = { profileId: "owner", requestId: "request", name: "Family" };

function setup() {
  const families = new Map<string, { id: string; name: string }>();
  let activeFamilyId: string | null = null;
  const key = ({ profileId, requestId }: CreateFamilyCommand) =>
    `${profileId}/${requestId}`;
  const members: FamilyRosterMember[] = [];
  const repository: FamilyManagementRepository = {
    async lockProfile() {},
    async findActiveMembershipFamilyId() {
      return activeFamilyId;
    },
    async reserveCreation(_tx, input) {
      return !families.has(key(input));
    },
    async createFamily(_tx, input) {
      const family = { id: input.requestId, name: input.name };
      families.set(key(input), family);
      activeFamilyId = family.id;
      return family;
    },
    async findAccessibleCreation(_tx, input) {
      const family = families.get(key(input));
      return family ? { family, originalName: family.name } : null;
    },
    async listForProfile(profileId) {
      return profileId === command.profileId
        ? [...families.values()].map((family) => ({ ...family, role: "OWNER" }))
        : [];
    },
    async findMembersForActiveMember(_familyId, profileId, _now) {
      return members.some(({ userId }) => userId === profileId)
        ? members
        : null;
    },
    async setMemberStatus() {},
    async clearMemberStatus() {},
  };
  const transactions: TransactionRunner = {
    async run(work) {
      return work({});
    },
  };
  const access = new FamilyAccessPolicy({
    async findForActiveMember() {
      return null;
    },
    async lockFamily() {
      return false;
    },
    async lockProfile() {},
    async findActiveMembershipRole() {
      return null;
    },
  });
  return {
    members,
    create: new CreateFamilyUseCase(repository, transactions, access),
    list: new ListMyFamiliesUseCase(repository),
    roster: new ListFamilyMembersUseCase(repository, access, {
      now: () => new Date(),
    }),
    clearMembership() {
      activeFamilyId = null;
    },
  };
}

it("creates once, replays the Family, and rejects different input for the same request", async () => {
  const { create, list } = setup();
  const family = { id: command.requestId, name: command.name };
  await expect(create.execute(command)).resolves.toEqual({
    family,
    created: true,
  });
  await expect(create.execute(command)).resolves.toEqual({
    family,
    created: false,
  });
  await expect(
    create.execute({ ...command, name: "Different" })
  ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });
  await expect(list.execute(command.profileId)).resolves.toEqual([
    { ...family, role: "OWNER" },
  ]);
  await expect(list.execute("outsider")).resolves.toEqual([]);
});

it("rejects a new Family while the Profile has an active Family", async () => {
  const context = setup();
  await context.create.execute(command);

  await expect(
    context.create.execute({
      ...command,
      requestId: "another-request",
      name: "Another Family",
    })
  ).rejects.toMatchObject({
    code: "ALREADY_IN_FAMILY",
    message: "Already belongs to a Family",
  });

  context.clearMembership();
  await expect(
    context.create.execute({
      ...command,
      requestId: "another-request",
      name: "Another Family",
    })
  ).resolves.toMatchObject({ created: true });
});

it("returns a roster to an active member and gives the standard error to an outsider", async () => {
  const { roster, members } = setup();
  members.push({
    userId: command.profileId,
    displayName: "Owner",
    avatarVersion: null,
    role: "OWNER",
    statusText: null,
    statusEmoji: null,
    statusExpiresAt: null,
  });
  await expect(roster.execute(command.profileId, "family")).resolves.toEqual(
    members
  );
  await expect(roster.execute("outsider", "family")).rejects.toMatchObject({
    code: "NOT_FOUND",
  });
});
