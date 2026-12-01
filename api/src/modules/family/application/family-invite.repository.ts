import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";
import type { FamilySummary } from "./family.repository.js";

export type NewFamilyInvite = {
  familyId: string;
  profileId: string;
  tokenHash: string;
  expiresAt: Date;
};

export type ClaimableInvite = {
  id: string;
  family: FamilySummary;
  expiresAt: Date;
  usedAt: Date | null;
  revokedAt: Date | null;
};

export abstract class FamilyInviteRepository {
  abstract lockActiveMemberRole(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<FamilyRole | null>;

  abstract insertInvite(
    tx: TransactionContext,
    invite: NewFamilyInvite
  ): Promise<string>;

  // Row-locks the invite so concurrent claims of one token run one at a time.
  abstract lockInviteByHash(
    tx: TransactionContext,
    tokenHash: string
  ): Promise<ClaimableInvite | null>;

  // Inserts or reactivates the membership. False when it is already active.
  abstract joinAsMember(
    tx: TransactionContext,
    familyId: string,
    profileId: string,
    joinedAt: Date
  ): Promise<boolean>;

  abstract markInviteUsed(
    tx: TransactionContext,
    inviteId: string,
    usedAt: Date
  ): Promise<void>;

  // Sets revoked_at on an unused, unrevoked invite of this Family.
  // Returns false only when the Family has no invite with this ID.
  abstract revokeInvite(
    tx: TransactionContext,
    familyId: string,
    inviteId: string,
    revokedAt: Date
  ): Promise<boolean>;
}
