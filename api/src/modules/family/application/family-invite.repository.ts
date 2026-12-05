import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";
import type { FamilySummary } from "./family.repository.js";

export type NewFamilyInvite = {
  familyId: string;
  profileId: string;
  tokenHash: string;
  expiresAt: Date;
};

export type FamilyInviteForClaim = {
  id: string;
  familyId: string;
  createdBy: string | null;
  claimedBy: string | null;
  expiresAt: Date;
  revokedAt: Date | null;
  usedAt: Date | null;
};

export abstract class FamilyInviteRepository {
  abstract lockProfile(
    tx: TransactionContext,
    profileId: string
  ): Promise<void>;
  abstract findActiveMembershipFamilyId(
    tx: TransactionContext,
    profileId: string
  ): Promise<string | null>;
  abstract lockActiveMemberRole(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<FamilyRole | null>;

  abstract insertInvite(
    tx: TransactionContext,
    invite: NewFamilyInvite
  ): Promise<void>;

  abstract lockInviteForClaim(
    tx: TransactionContext,
    tokenHash: string
  ): Promise<FamilyInviteForClaim | null>;

  abstract readClaimFamily(
    tx: TransactionContext,
    familyId: string
  ): Promise<FamilySummary>;

  abstract readClaimMembership(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<{ role: FamilyRole; status: "ACTIVE" | "INACTIVE" } | null>;

  abstract insertClaimMembership(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<boolean>;

  abstract markInviteUsed(
    tx: TransactionContext,
    inviteId: string,
    profileId: string,
    usedAt: Date
  ): Promise<void>;
}
