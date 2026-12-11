import { NotFoundError } from "../../../shared/domain-error.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import { FamilyRepository, type FamilySummary } from "./family.repository.js";

const familyId = "00000000-0000-4000-8000-000000000001";
const memberA = "00000000-0000-4000-8000-000000000002";
const memberB = "00000000-0000-4000-8000-000000000003";

it("locks the Family then distinct Profile rows in UUID order before membership reads", async () => {
  const events: string[] = [];
  const repository = new (class extends FamilyRepository {
    findForActiveMember(): Promise<FamilySummary | null> {
      return Promise.resolve(null);
    }
    async lockFamily(_tx: TransactionContext) {
      events.push("family");
      return true;
    }
    async lockProfile(_tx: TransactionContext, profileId: string) {
      events.push(`profile:${profileId}`);
    }
    async findActiveMembershipRole(
      _tx: TransactionContext,
      _familyId: string,
      profileId: string
    ): Promise<FamilyRole | null> {
      events.push(`membership:${profileId}`);
      return "MEMBER";
    }
  })();
  const policy = new FamilyAccessPolicy(repository);

  await policy.requireActiveMembersInTransaction(
    {} as TransactionContext,
    familyId,
    [memberB, memberA, memberB.toUpperCase()]
  );

  expect(events).toEqual([
    "family",
    `profile:${memberA}`,
    `profile:${memberB}`,
    `membership:${memberA}`,
    `membership:${memberB}`,
  ]);
});

it("returns the Family when the scoped query finds an active membership", async () => {
  const repository = new (class extends FamilyRepository {
    findForActiveMember(): Promise<FamilySummary | null> {
      return Promise.resolve({ id: familyId, name: "Test family" });
    }
    async lockFamily() {
      return true;
    }
    async lockProfile() {}
    async findActiveMembershipRole(): Promise<FamilyRole | null> {
      return "MEMBER";
    }
  })();
  const policy = new FamilyAccessPolicy(repository);

  await expect(
    policy.getFamilyForActiveMember(memberA, familyId)
  ).resolves.toEqual({ id: familyId, name: "Test family" });
});

it("answers 404 when the scoped query finds nothing (inactive membership or missing Family)", async () => {
  const repository = new (class extends FamilyRepository {
    findForActiveMember(): Promise<FamilySummary | null> {
      return Promise.resolve(null);
    }
    async lockFamily() {
      return true;
    }
    async lockProfile() {}
    async findActiveMembershipRole(): Promise<FamilyRole | null> {
      return null;
    }
  })();
  const policy = new FamilyAccessPolicy(repository);

  await expect(
    policy.getFamilyForActiveMember(memberA, familyId)
  ).rejects.toBeInstanceOf(NotFoundError);
  await expect(
    policy.requireAccessible(Promise.resolve(null))
  ).rejects.toBeInstanceOf(NotFoundError);
});

it("rejects the whole operation when any requested Profile is inactive", async () => {
  const repository = new (class extends FamilyRepository {
    findForActiveMember(): Promise<FamilySummary | null> {
      return Promise.resolve(null);
    }
    async lockFamily() {
      return true;
    }
    async lockProfile() {}
    async findActiveMembershipRole(
      _tx: TransactionContext,
      _familyId: string,
      profileId: string
    ): Promise<FamilyRole | null> {
      return profileId === memberA ? "MEMBER" : null;
    }
  })();
  const policy = new FamilyAccessPolicy(repository);

  await expect(
    policy.requireActiveMembersInTransaction(
      {} as TransactionContext,
      familyId,
      [memberA, memberB]
    )
  ).rejects.toBeInstanceOf(NotFoundError);
});
