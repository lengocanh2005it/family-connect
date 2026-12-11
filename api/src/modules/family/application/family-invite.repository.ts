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

export type FamilyInvitePreviewRow = {
  familyName: string;
  /** Null when created_by is null or the inviter Profile no longer exists. */
  inviterName: string | null;
  createdBy: string | null;
  expiresAt: Date;
  revokedAt: Date | null;
  usedAt: Date | null;
};

export type FamilyInviteSummary = {
  id: string;
  createdAt: Date;
  expiresAt: Date;
  revokedAt: Date | null;
};

export type FamilyInviteForRevoke = FamilyInviteSummary & {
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

  /** Unlocked read of the invite's Family id, used to take locks in global order. */
  abstract findInviteFamilyId(
    tx: TransactionContext,
    tokenHash: string
  ): Promise<string | null>;
  /** Locks the Family row FOR UPDATE. Returns false when it does not exist. */
  abstract lockFamilyForClaim(
    tx: TransactionContext,
    familyId: string
  ): Promise<boolean>;

  abstract lockInviteForClaim(
    tx: TransactionContext,
    tokenHash: string,
    familyId: string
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

  /** Read-only lookup by token hash for invite preview; never consumes the invite. */
  abstract readInviteForPreview(
    tokenHash: string
  ): Promise<FamilyInvitePreviewRow | null>;

  abstract listOutstandingInvites(
    tx: TransactionContext,
    familyId: string,
    now: Date
  ): Promise<FamilyInviteSummary[]>;

  /** Locks the invite row FOR UPDATE (same row claim locks) within its Family. */
  abstract lockInviteById(
    tx: TransactionContext,
    inviteId: string,
    familyId: string
  ): Promise<FamilyInviteForRevoke | null>;

  abstract markInviteRevoked(
    tx: TransactionContext,
    inviteId: string,
    revokedAt: Date
  ): Promise<void>;
}
