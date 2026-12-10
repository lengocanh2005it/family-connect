/**
 * Unit tests for UpdateShareUseCase (W2-T1).
 *
 * Seam: UpdateShareUseCase.execute(cmd) (with in-memory fakes for
 * Clock, FamilyAccessPolicy, LocationShareRepository, TransactionRunner).
 */

import {
  GoneError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import {
  buildFakeAccessPolicy,
  FakeClock,
  FakeLocationShareRepository,
  FakeTransactionRunner,
} from "./fakes.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { FamilyRepository } from "../../family/application/family.repository.js";
import { UpdateShareUseCase } from "./update-share.use-case.js";

const FAMILY_ID = "fam-1";
const OWNER_ID = "user-owner";
const MEMBER_A = "user-a";
const MEMBER_B = "user-b";
const MEMBER_C = "user-c";
const OUTSIDER_ID = "user-outsider";

describe("UpdateShareUseCase", () => {
  let clock: FakeClock;
  let shares: FakeLocationShareRepository;
  let transactions: FakeTransactionRunner;
  let useCase: UpdateShareUseCase;

  beforeEach(() => {
    clock = new FakeClock(new Date("2026-11-27T10:00:00.000Z"));
    shares = new FakeLocationShareRepository();
    transactions = new FakeTransactionRunner();

    const { familyRepo, familyAccess } = buildFakeAccessPolicy();
    for (const memberId of [OWNER_ID, MEMBER_A, MEMBER_B, MEMBER_C]) {
      familyRepo.addMember(FAMILY_ID, memberId);
    }

    useCase = new UpdateShareUseCase(clock, familyAccess, shares, transactions);
  });

  function seedActiveShare(overrides?: {
    id?: string;
    ownerUserId?: string;
    visibilityMode?: "FAMILY" | "RECIPIENTS";
    recipients?: string[];
    state?: "ACTIVE" | "STOPPED" | "EXPIRED";
    expiresAt?: Date;
    revokedAt?: Date | null;
  }) {
    const id = overrides?.id ?? "share-1";
    shares._seed({
      id,
      familyId: FAMILY_ID,
      ownerUserId: overrides?.ownerUserId ?? OWNER_ID,
      state: overrides?.state ?? "ACTIVE",
      visibilityMode: overrides?.visibilityMode ?? "FAMILY",
      commandId: `cmd-${id}`,
      startedAt: new Date("2026-11-27T09:50:00.000Z"),
      expiresAt: overrides?.expiresAt ?? new Date("2026-11-27T10:30:00.000Z"),
      revokedAt: overrides?.revokedAt ?? null,
      recipients: overrides?.recipients ?? [],
      lastSeq: 1,
    });
    return id;
  }

  it("switches from FAMILY to RECIPIENTS and updates visible recipients", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    const updated = await useCase.execute({
      callerId: OWNER_ID,
      shareId,
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_A, MEMBER_B],
    });

    expect(updated.visibilityMode).toBe("RECIPIENTS");
    expect(updated.recipients).toEqual([MEMBER_A, MEMBER_B]);

    const visibleToA = await shares.listFamilySharesForRecipient(
      FAMILY_ID,
      MEMBER_A
    );
    const visibleToC = await shares.listFamilySharesForRecipient(
      FAMILY_ID,
      MEMBER_C
    );
    expect(visibleToA).toHaveLength(1);
    expect(visibleToC).toHaveLength(0);
  });

  it("switches from RECIPIENTS to FAMILY and clears explicit recipients", async () => {
    const shareId = seedActiveShare({
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_A],
    });

    const updated = await useCase.execute({
      callerId: OWNER_ID,
      shareId,
      visibilityMode: "FAMILY",
    });

    expect(updated.visibilityMode).toBe("FAMILY");
    expect(updated.recipients).toEqual([]);

    const visibleToC = await shares.listFamilySharesForRecipient(
      FAMILY_ID,
      MEMBER_C
    );
    expect(visibleToC).toHaveLength(1);
  });

  it("adds and removes recipients and revokes access for removed recipient immediately", async () => {
    const shareId = seedActiveShare({
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_A, MEMBER_B],
    });

    const updated = await useCase.execute({
      callerId: OWNER_ID,
      shareId,
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_A, MEMBER_C],
    });

    expect(updated.recipients).toEqual([MEMBER_A, MEMBER_C]);

    const visibleToA = await shares.listFamilySharesForRecipient(
      FAMILY_ID,
      MEMBER_A
    );
    const visibleToB = await shares.listFamilySharesForRecipient(
      FAMILY_ID,
      MEMBER_B
    );
    const visibleToC = await shares.listFamilySharesForRecipient(
      FAMILY_ID,
      MEMBER_C
    );
    expect(visibleToA).toHaveLength(1);
    expect(visibleToB).toHaveLength(0);
    expect(visibleToC).toHaveLength(1);
  });

  it("updates recipients when visibilityMode is omitted and deduplicates IDs", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    const updated = await useCase.execute({
      callerId: OWNER_ID,
      shareId,
      recipients: [MEMBER_A, MEMBER_A, MEMBER_B],
    });

    expect(updated.visibilityMode).toBe("RECIPIENTS");
    expect(updated.recipients).toEqual([MEMBER_A, MEMBER_B]);
  });

  it("rejects recipientId outside the family with NotFoundError", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "RECIPIENTS",
        recipients: [MEMBER_A, OUTSIDER_ID],
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("rejects empty recipients for RECIPIENTS mode with ValidationError", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "RECIPIENTS",
        recipients: [],
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("rejects switching from FAMILY to RECIPIENTS without recipients", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "RECIPIENTS",
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("rejects non-empty recipients when visibilityMode is FAMILY", async () => {
    const shareId = seedActiveShare({
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_A],
    });

    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "FAMILY",
        recipients: [MEMBER_A],
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("returns NotFoundError when share does not exist", async () => {
    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId: "non-existent",
        visibilityMode: "FAMILY",
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("returns NotFoundError when another family member (non-owner) calls update", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    await expect(
      useCase.execute({
        callerId: MEMBER_A,
        shareId,
        visibilityMode: "RECIPIENTS",
        recipients: [MEMBER_B],
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("returns NotFoundError when an outsider from another family calls update", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    await expect(
      useCase.execute({
        callerId: OUTSIDER_ID,
        shareId,
        visibilityMode: "FAMILY",
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("throws GoneError when share is revoked/stopped", async () => {
    const shareId = seedActiveShare({
      state: "STOPPED",
      revokedAt: new Date("2026-11-27T09:55:00.000Z"),
    });

    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "FAMILY",
      })
    ).rejects.toBeInstanceOf(GoneError);
  });

  it("throws GoneError when share is expired (including now === expiresAt)", async () => {
    const shareId = seedActiveShare({
      expiresAt: clock.now(),
    });

    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "FAMILY",
      })
    ).rejects.toBeInstanceOf(GoneError);
  });

  it("preserves concurrent recipient removal when visibilityMode is RECIPIENTS and recipients is omitted", async () => {
    const shareId = seedActiveShare({
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_A, MEMBER_B],
    });

    const originalFindByIdForUpdate = shares.findByIdForUpdate.bind(shares);
    shares.findByIdForUpdate = async (id, tx) => {
      // Simulate a concurrent update removing MEMBER_B before this write acquires the lock.
      await shares.updateRecipients({
        shareId: id,
        visibilityMode: "RECIPIENTS",
        recipients: [MEMBER_A],
      });
      return originalFindByIdForUpdate(id, tx);
    };

    const updated = await useCase.execute({
      callerId: OWNER_ID,
      shareId,
      visibilityMode: "RECIPIENTS",
    });

    expect(updated.recipients).toEqual([MEMBER_A]);
    expect(
      await shares.listFamilySharesForRecipient(FAMILY_ID, MEMBER_B)
    ).toHaveLength(0);
  });

  it("throws GoneError if share is stopped before acquiring write lock", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    const originalFindByIdForUpdate = shares.findByIdForUpdate.bind(shares);
    shares.findByIdForUpdate = async (id, tx) => {
      await shares.stop(id, clock.now());
      return originalFindByIdForUpdate(id, tx);
    };

    await expect(
      useCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "RECIPIENTS",
        recipients: [MEMBER_A],
      })
    ).rejects.toBeInstanceOf(GoneError);
  });

  it("returns NotFoundError when share owner's family membership is inactive", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });

    const { familyRepo, familyAccess } = buildFakeAccessPolicy();
    familyRepo.addMember(FAMILY_ID, MEMBER_A);
    // OWNER_ID is not an active member of FAMILY_ID
    const inactiveOwnerUseCase = new UpdateShareUseCase(
      clock,
      familyAccess,
      shares,
      transactions
    );

    await expect(
      inactiveOwnerUseCase.execute({
        callerId: OWNER_ID,
        shareId,
        visibilityMode: "FAMILY",
      })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("locks every target Profile before locking and updating the share", async () => {
    const shareId = seedActiveShare({ visibilityMode: "FAMILY" });
    const events: string[] = [];
    const families = new (class extends FamilyRepository {
      findForActiveMember() {
        return Promise.resolve({ id: FAMILY_ID, name: "Family" });
      }
      async lockFamily() {
        events.push("family");
        return true;
      }
      async lockProfile(_tx: never, profileId: string) {
        events.push(`profile:${profileId}`);
      }
      async findActiveMembershipRole(
        _tx: never,
        _familyId: string,
        profileId: string
      ) {
        events.push(`membership:${profileId}`);
        return "MEMBER" as const;
      }
    })();
    const access = new FamilyAccessPolicy(families);
    const findByIdForUpdate = shares.findByIdForUpdate.bind(shares);
    shares.findByIdForUpdate = async (id, tx) => {
      events.push("share-lock");
      return findByIdForUpdate(id, tx);
    };
    const updateRecipients = shares.updateRecipients.bind(shares);
    shares.updateRecipients = async (data, tx) => {
      events.push("share-update");
      return updateRecipients(data, tx);
    };
    const useCaseWithLockTrace = new UpdateShareUseCase(
      clock,
      access,
      shares,
      transactions
    );

    await useCaseWithLockTrace.execute({
      callerId: OWNER_ID,
      shareId,
      visibilityMode: "RECIPIENTS",
      recipients: [MEMBER_A],
    });

    expect(events).toEqual([
      "family",
      `profile:${MEMBER_A}`,
      `profile:${OWNER_ID}`,
      `membership:${MEMBER_A}`,
      `membership:${OWNER_ID}`,
      "share-lock",
      "share-update",
    ]);
  });
});
