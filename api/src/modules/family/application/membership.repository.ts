import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";

export type ActiveMember = { userId: string; role: FamilyRole };

export abstract class MembershipRepository {
  /**
   * Locks the Family so membership changes in it run one at a time, then
   * returns its active members. Returns [] for a missing Family.
   */
  abstract lockActiveMembers(
    tx: TransactionContext,
    familyId: string
  ): Promise<ActiveMember[]>;

  abstract setRole(
    tx: TransactionContext,
    familyId: string,
    profileId: string,
    role: FamilyRole
  ): Promise<void>;

  abstract deactivate(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void>;

  /** Revokes the Family's unused invites, so nobody joins a dissolved Family. */
  abstract revokeOpenInvites(
    tx: TransactionContext,
    familyId: string,
    revokedAt: Date
  ): Promise<void>;

  /**
   * Revokes the unused invites one member created. An invite carries its
   * creator's Owner authority, so it ends when they stop being Owner or leave.
   */
  abstract revokeInvitesCreatedBy(
    tx: TransactionContext,
    familyId: string,
    creatorId: string,
    revokedAt: Date
  ): Promise<void>;
}
