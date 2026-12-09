/**
 * Profile privacy use cases (issue #49).
 *
 * Layer: application. Owns viewer permission policy, Profile-scoped
 * idempotency and the deletion-request state transitions; the repository port
 * only reads and writes rows.
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import {
  PrivacyRepository,
  type DeletionReceipt,
  type LocationViewer,
  type PrivacyOverview,
} from "./privacy.repository.js";

@Injectable()
export class GetPrivacyOverviewUseCase {
  constructor(
    private readonly transactions: TransactionRunner,
    private readonly privacy: PrivacyRepository,
    private readonly clock: Clock
  ) {}

  execute(profileId: string): Promise<PrivacyOverview> {
    return this.transactions.run(
      async (tx) => {
        const now = this.clock.now();
        const shares = await this.privacy.listActiveShares(tx, profileId, now);
        const members = await this.privacy.listActiveMembers(tx, [
          ...new Set(shares.map((share) => share.familyId)),
        ]);
        const viewers = new Map<string, LocationViewer>();
        const sessions = shares.map((share) => {
          const recipients = [...share.recipients].sort();
          const ownerActive = members.some(
            (member) =>
              member.familyId === share.familyId && member.userId === profileId
          );
          const permitted = members
            .filter(
              (member) =>
                ownerActive &&
                member.familyId === share.familyId &&
                member.userId !== profileId &&
                (share.visibilityMode === "FAMILY" ||
                  recipients.includes(member.userId))
            )
            .map((member) => ({
              userId: member.userId,
              displayName: member.displayName,
            }));
          for (const viewer of permitted) viewers.set(viewer.userId, viewer);
          return {
            id: share.id,
            familyId: share.familyId,
            state: "ACTIVE" as const,
            visibilityMode: share.visibilityMode,
            recipients,
            startedAt: share.startedAt.toISOString(),
            expiresAt: share.expiresAt.toISOString(),
            viewers: permitted,
          };
        });
        return {
          sessions,
          viewers: [...viewers.values()].sort((left, right) =>
            left.userId.localeCompare(right.userId)
          ),
          updatedAt: now.toISOString(),
        };
      },
      { isolationLevel: "RepeatableRead" }
    );
  }
}

@Injectable()
export class StopAllSharingUseCase {
  constructor(
    private readonly transactions: TransactionRunner,
    private readonly privacy: PrivacyRepository,
    private readonly clock: Clock
  ) {}

  execute(profileId: string, commandId: string): Promise<void> {
    return this.transactions.run(
      async (tx) => {
        await this.privacy.lockProfile(tx, profileId);
        if (await this.privacy.findStopAllCommand(tx, profileId, commandId)) {
          return;
        }
        const now = this.clock.now();
        await this.privacy.revokeActiveShares(tx, profileId, now);
        await this.privacy.recordStopAllCommand(tx, profileId, commandId, now);
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}

@Injectable()
export class RequestDataDeletionUseCase {
  constructor(
    private readonly transactions: TransactionRunner,
    private readonly privacy: PrivacyRepository
  ) {}

  execute(profileId: string, requestId: string): Promise<DeletionReceipt> {
    return this.transactions.run(
      async (tx) => {
        await this.privacy.lockProfile(tx, profileId);
        let request = await this.privacy.findDeletionByRequestId(
          tx,
          profileId,
          requestId
        );
        if (!request) {
          request =
            (await this.privacy.findPendingDeletion(tx, profileId)) ??
            (await this.privacy.createDeletionRequest(
              tx,
              profileId,
              requestId
            ));
          await this.privacy.recordDeletionAlias(
            tx,
            profileId,
            requestId,
            request.requestId
          );
        }
        return {
          requestId: request.requestId,
          state: request.state,
          createdAt: request.createdAt.toISOString(),
          resolvedAt: request.resolvedAt?.toISOString() ?? null,
        };
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
