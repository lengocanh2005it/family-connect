import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilyRole } from "./family-management.repository.js";

export type LifecycleAction = "LEAVE" | "DISSOLVE" | "REMOVE";

export type LifecycleCommandRecord = {
  action: LifecycleAction;
  familyId: string | null;
  transferToUserId: string | null;
};

export type MembershipRecord = {
  role: FamilyRole;
  status: "ACTIVE" | "INACTIVE";
};

export type NewCleanupTask = {
  dedupKey: string;
  kind: "MEDIA_DELETE" | "REALTIME_EVICT";
  familyId: string;
  userId?: string | null;
  storagePath?: string | null;
};

export type CleanupTaskRecord = NewCleanupTask & {
  id: string;
  attempts: number;
};

export abstract class FamilyLifecycleRepository {
  /** Locks the Family row FOR UPDATE. Returns false when it does not exist. */
  abstract lockFamily(
    tx: TransactionContext,
    familyId: string
  ): Promise<boolean>;
  /** Locks the given Profile rows FOR UPDATE in stable UUID order. */
  abstract lockProfiles(
    tx: TransactionContext,
    profileIds: string[]
  ): Promise<void>;
  abstract findCommand(
    tx: TransactionContext,
    profileId: string,
    requestId: string
  ): Promise<LifecycleCommandRecord | null>;
  abstract insertCommand(
    tx: TransactionContext,
    command: {
      profileId: string;
      requestId: string;
      action: LifecycleAction;
      familyId: string;
      transferToUserId: string | null;
    }
  ): Promise<void>;
  abstract findMembership(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<MembershipRecord | null>;
  abstract setMembershipInactive(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void>;
  abstract promoteToOwner(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void>;
  /** Media paths and ACTIVE member ids of a Family, read inside the dissolve tx. */
  abstract collectDissolveData(
    tx: TransactionContext,
    familyId: string
  ): Promise<{ mediaPaths: string[]; activeMemberIds: string[] }>;
  abstract deleteFamily(
    tx: TransactionContext,
    familyId: string
  ): Promise<void>;
  abstract createCleanupTasks(
    tx: TransactionContext,
    tasks: NewCleanupTask[]
  ): Promise<void>;
  abstract findDueCleanupTasks(
    now: Date,
    limit: number
  ): Promise<CleanupTaskRecord[]>;
  abstract completeCleanupTask(taskId: string, at: Date): Promise<void>;
  abstract rescheduleCleanupTask(
    taskId: string,
    attempts: number,
    nextAttemptAt: Date,
    error: string
  ): Promise<void>;
}
