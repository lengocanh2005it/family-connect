import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";

export type NewFamilyInvite = {
  familyId: string;
  profileId: string;
  tokenHash: string;
  expiresAt: Date;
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
  ): Promise<void>;
}
