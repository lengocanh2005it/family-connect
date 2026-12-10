import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import {
  FamilyLifecycleRepository,
  type LifecycleCommandRecord,
} from "./family-lifecycle.repository.js";
import { MembershipRevocationPort } from "./membership-revocation.port.js";

export class RequestIdConflictError extends ConflictError {
  override readonly code = "REQUEST_ID_CONFLICT";
  constructor(message = "Request ID was used with a different payload") {
    super(message);
  }
}

export class InvalidOwnerTransferError extends ValidationError {
  override readonly code: string = "INVALID_OWNER_TRANSFER";
  constructor() {
    super("Only the Family Owner may transfer ownership");
  }
}

export class OwnerMustTransferOrDissolveError extends ConflictError {
  override readonly code = "OWNER_MUST_TRANSFER_OR_DISSOLVE";
  constructor() {
    super("Family Owner must transfer ownership or dissolve the Family");
  }
}

export class InvalidMemberRemovalError extends ValidationError {
  override readonly code: string = "INVALID_MEMBER_REMOVAL";
  constructor() {
    super("The Family Owner cannot be removed through this operation");
  }
}

const notFound = () => new NotFoundError("Not found");
const norm = (id: string) => id.toLowerCase();

function checkReplay(
  existing: LifecycleCommandRecord | null,
  expected: LifecycleCommandRecord
): boolean {
  if (!existing) return false;
  if (
    existing.action !== expected.action ||
    existing.familyId !== expected.familyId ||
    existing.transferToUserId !== expected.transferToUserId
  ) {
    throw new RequestIdConflictError();
  }
  return true;
}

@Injectable()
export class LeaveFamilyUseCase {
  constructor(
    private readonly lifecycle: FamilyLifecycleRepository,
    private readonly transactions: TransactionRunner,
    private readonly revocation: MembershipRevocationPort,
    private readonly clock: Clock
  ) {}

  async execute(input: {
    profileId: string;
    familyId: string;
    requestId: string;
    transferToUserId?: string | null;
  }): Promise<void> {
    const profileId = norm(input.profileId);
    const familyId = norm(input.familyId);
    const requestId = norm(input.requestId);
    const transferToUserId = input.transferToUserId
      ? norm(input.transferToUserId)
      : null;
    await this.transactions.run(
      async (tx) => {
        const familyExists = await this.lifecycle.lockFamily(tx, familyId);
        const affected = transferToUserId
          ? [profileId, transferToUserId]
          : [profileId];
        await this.lifecycle.lockProfiles(tx, affected);
        const expected: LifecycleCommandRecord = {
          action: "LEAVE",
          familyId,
          transferToUserId,
        };
        if (
          checkReplay(
            await this.lifecycle.findCommand(tx, profileId, requestId),
            expected
          )
        ) {
          return;
        }
        if (!familyExists) throw notFound();
        const membership = await this.lifecycle.findMembership(
          tx,
          familyId,
          profileId
        );
        if (!membership || membership.status !== "ACTIVE") throw notFound();

        if (membership.role === "MEMBER") {
          if (transferToUserId) throw new InvalidOwnerTransferError();
        } else {
          if (!transferToUserId || transferToUserId === profileId) {
            throw new OwnerMustTransferOrDissolveError();
          }
          const target = await this.lifecycle.findMembership(
            tx,
            familyId,
            transferToUserId
          );
          if (
            !target ||
            target.status !== "ACTIVE" ||
            target.role !== "MEMBER"
          ) {
            throw new OwnerMustTransferOrDissolveError();
          }
          await this.lifecycle.promoteToOwner(tx, familyId, transferToUserId);
        }

        const at = this.clock.now();
        await this.revocation.revoke(tx, familyId, profileId, at);
        await this.lifecycle.setMembershipInactive(tx, familyId, profileId);
        await this.lifecycle.insertCommand(tx, {
          profileId,
          requestId,
          action: "LEAVE",
          familyId,
          transferToUserId,
        });
        await this.lifecycle.createCleanupTasks(tx, [
          {
            dedupKey: `realtime:leave:${familyId}:${profileId}:${requestId}`,
            kind: "REALTIME_EVICT",
            familyId,
            userId: profileId,
          },
        ]);
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}

@Injectable()
export class DissolveFamilyUseCase {
  constructor(
    private readonly lifecycle: FamilyLifecycleRepository,
    private readonly transactions: TransactionRunner
  ) {}

  async execute(input: {
    profileId: string;
    familyId: string;
    requestId: string;
  }): Promise<void> {
    const profileId = norm(input.profileId);
    const familyId = norm(input.familyId);
    const requestId = norm(input.requestId);
    await this.transactions.run(
      async (tx) => {
        const familyExists = await this.lifecycle.lockFamily(tx, familyId);
        const { mediaPaths, activeMemberIds } =
          await this.lifecycle.collectDissolveData(tx, familyId);
        await this.lifecycle.lockProfiles(tx, [profileId, ...activeMemberIds]);
        const expected: LifecycleCommandRecord = {
          action: "DISSOLVE",
          familyId,
          transferToUserId: null,
        };
        if (
          checkReplay(
            await this.lifecycle.findCommand(tx, profileId, requestId),
            expected
          )
        ) {
          return;
        }
        if (!familyExists) throw notFound();
        const membership = await this.lifecycle.findMembership(
          tx,
          familyId,
          profileId
        );
        if (!membership || membership.status !== "ACTIVE") throw notFound();
        if (membership.role !== "OWNER") {
          throw new ForbiddenError("Family Owner required");
        }

        await this.lifecycle.insertCommand(tx, {
          profileId,
          requestId,
          action: "DISSOLVE",
          familyId,
          transferToUserId: null,
        });
        await this.lifecycle.createCleanupTasks(tx, [
          ...mediaPaths.map((storagePath) => ({
            dedupKey: `media:dissolve:${familyId}:${storagePath}`,
            kind: "MEDIA_DELETE" as const,
            familyId,
            storagePath,
          })),
          ...activeMemberIds.map((userId) => ({
            dedupKey: `realtime:dissolve:${familyId}:${userId}:${requestId}`,
            kind: "REALTIME_EVICT" as const,
            familyId,
            userId,
          })),
        ]);
        // Cascades close memberships, shares, conversations, moments and media rows.
        await this.lifecycle.deleteFamily(tx, familyId);
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}

@Injectable()
export class RemoveFamilyMemberUseCase {
  constructor(
    private readonly lifecycle: FamilyLifecycleRepository,
    private readonly transactions: TransactionRunner,
    private readonly revocation: MembershipRevocationPort,
    private readonly clock: Clock
  ) {}

  async execute(input: {
    profileId: string;
    familyId: string;
    targetUserId: string;
    requestId: string;
  }): Promise<void> {
    const profileId = norm(input.profileId);
    const familyId = norm(input.familyId);
    const targetUserId = norm(input.targetUserId);
    const requestId = norm(input.requestId);
    await this.transactions.run(
      async (tx) => {
        const familyExists = await this.lifecycle.lockFamily(tx, familyId);
        await this.lifecycle.lockProfiles(tx, [profileId, targetUserId]);
        // Replay/conflict is decided before any membership check, so a retry
        // after a successful remove still returns 204 (#30 review).
        const expected: LifecycleCommandRecord = {
          action: "REMOVE",
          familyId,
          transferToUserId: targetUserId,
        };
        if (
          checkReplay(
            await this.lifecycle.findCommand(tx, profileId, requestId),
            expected
          )
        ) {
          return;
        }
        if (!familyExists) throw notFound();
        const membership = await this.lifecycle.findMembership(
          tx,
          familyId,
          profileId
        );
        if (!membership || membership.status !== "ACTIVE") throw notFound();
        if (membership.role !== "OWNER") {
          throw new ForbiddenError("Family Owner required");
        }
        if (targetUserId === profileId) {
          throw new InvalidMemberRemovalError();
        }
        const target = await this.lifecycle.findMembership(
          tx,
          familyId,
          targetUserId
        );
        if (!target || target.status !== "ACTIVE" || target.role !== "MEMBER") {
          throw notFound();
        }
        const at = this.clock.now();
        await this.revocation.revoke(tx, familyId, targetUserId, at);
        await this.lifecycle.setMembershipInactive(tx, familyId, targetUserId);
        await this.lifecycle.insertCommand(tx, {
          profileId,
          requestId,
          action: "REMOVE",
          familyId,
          transferToUserId: targetUserId,
        });
        await this.lifecycle.createCleanupTasks(tx, [
          {
            dedupKey: `realtime:remove:${familyId}:${targetUserId}:${requestId}`,
            kind: "REALTIME_EVICT",
            familyId,
            userId: targetUserId,
          },
        ]);
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
