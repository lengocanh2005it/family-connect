import type { TransactionContext } from "../../../shared/transaction-runner.js";

export interface LocationViewer {
  userId: string;
  displayName: string;
}

export interface PrivacyShare {
  id: string;
  familyId: string;
  state: "ACTIVE";
  visibilityMode: "FAMILY" | "RECIPIENTS";
  recipients: string[];
  startedAt: string;
  expiresAt: string;
  viewers: LocationViewer[];
}

export interface PrivacyOverview {
  sessions: PrivacyShare[];
  viewers: LocationViewer[];
  updatedAt: string;
}

export interface DeletionReceipt {
  requestId: string;
  state: "PENDING" | "RESOLVED";
  createdAt: string;
  resolvedAt: string | null;
}

export interface PrivacyShareRow {
  id: string;
  familyId: string;
  visibilityMode: "FAMILY" | "RECIPIENTS";
  recipients: string[];
  startedAt: Date;
  expiresAt: Date;
}

export interface FamilyMemberView {
  familyId: string;
  userId: string;
  displayName: string;
}

export interface DeletionRequestRow {
  requestId: string;
  state: "PENDING" | "RESOLVED";
  createdAt: Date;
  resolvedAt: Date | null;
}

export abstract class PrivacyRepository {
  abstract listActiveShares(
    tx: TransactionContext,
    profileId: string,
    now: Date
  ): Promise<PrivacyShareRow[]>;
  abstract listActiveMembers(
    tx: TransactionContext,
    familyIds: string[]
  ): Promise<FamilyMemberView[]>;
  abstract lockProfile(
    tx: TransactionContext,
    profileId: string
  ): Promise<void>;
  abstract findStopAllCommand(
    tx: TransactionContext,
    profileId: string,
    commandId: string
  ): Promise<boolean>;
  abstract revokeActiveShares(
    tx: TransactionContext,
    profileId: string,
    now: Date
  ): Promise<void>;
  abstract recordStopAllCommand(
    tx: TransactionContext,
    profileId: string,
    commandId: string,
    executedAt: Date
  ): Promise<void>;
  abstract findDeletionByRequestId(
    tx: TransactionContext,
    profileId: string,
    requestId: string
  ): Promise<DeletionRequestRow | null>;
  abstract findPendingDeletion(
    tx: TransactionContext,
    profileId: string
  ): Promise<DeletionRequestRow | null>;
  abstract createDeletionRequest(
    tx: TransactionContext,
    profileId: string,
    requestId: string
  ): Promise<DeletionRequestRow>;
  abstract recordDeletionAlias(
    tx: TransactionContext,
    profileId: string,
    requestId: string,
    canonicalRequestId: string
  ): Promise<void>;
}
