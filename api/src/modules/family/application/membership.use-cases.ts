import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import {
  TransactionRunner,
  type TransactionContext,
} from "../../../shared/transaction-runner.js";
import { FamilyRoomEviction } from "../../realtime/application/hint-publisher.js";
import { MembershipRevocationRegistry } from "./membership-revocation.js";
import {
  MembershipRepository,
  type ActiveMember,
} from "./membership.repository.js";

class OwnerTransferRequiredError extends ConflictError {
  override readonly code = "OWNER_TRANSFER_REQUIRED";
}

function requireMember(members: ActiveMember[], profileId: string) {
  const member = members.find(({ userId }) => userId === profileId);
  // Missing Family, outsider and inactive membership look the same.
  if (!member) throw new NotFoundError("Not found");
  return member;
}

function requireOwner(members: ActiveMember[], profileId: string) {
  if (requireMember(members, profileId).role !== "OWNER") {
    throw new ForbiddenError("Family Owner required");
  }
}

/**
 * Leave, transfer ownership and remove member (F02, W2-N4, W2-N5). Each runs
 * in one transaction that first locks the Family, so membership changes in a
 * Family run one at a time and the "exactly one active OWNER" rule (ADR 0002)
 * holds under concurrent requests. Decorated so subclasses inherit its
 * constructor parameters for dependency injection.
 */
@Injectable()
abstract class MembershipChange {
  constructor(
    protected readonly members: MembershipRepository,
    private readonly transactions: TransactionRunner,
    private readonly revocation: MembershipRevocationRegistry,
    private readonly eviction: FamilyRoomEviction,
    protected readonly clock: Clock
  ) {}

  protected change(
    familyId: string,
    work: (tx: TransactionContext, members: ActiveMember[]) => Promise<void>
  ): Promise<void> {
    return this.transactions.run(
      async (tx) =>
        work(tx, await this.members.lockActiveMembers(tx, familyId)),
      { isolationLevel: "ReadCommitted" }
    );
  }

  /**
   * Makes the membership INACTIVE and, in the same transaction, lets every
   * module cut the user off (shares, recipients, conversations), and revokes
   * the invites the user created. Sockets leave the family rooms only once
   * that has committed.
   */
  protected async deactivate(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void> {
    await this.members.deactivate(tx, familyId, profileId);
    await this.revokeInvitesOf(tx, familyId, profileId);
    await this.revocation.revoke(tx, {
      familyId,
      profileId,
      revokedAt: this.clock.now(),
    });
    this.transactions.afterCommit(tx, () =>
      this.eviction.evictFromFamily(profileId, familyId)
    );
  }

  /**
   * An invite carries its creator's Owner authority (security review), so it
   * ends in the same transaction as that authority: transfer, leave, removal.
   */
  protected revokeInvitesOf(
    tx: TransactionContext,
    familyId: string,
    creatorId: string
  ): Promise<void> {
    return this.members.revokeInvitesCreatedBy(
      tx,
      familyId,
      creatorId,
      this.clock.now()
    );
  }
}

@Injectable()
export class LeaveFamilyUseCase extends MembershipChange {
  /**
   * A Member leaves. The Owner must transfer ownership first, unless they are
   * the last active member: then leaving dissolves the Family (no active
   * member is left, so every route answers 404).
   */
  execute(profileId: string, familyId: string): Promise<void> {
    return this.change(familyId, async (tx, members) => {
      const me = requireMember(members, profileId);
      if (me.role === "OWNER" && members.length > 1) {
        throw new OwnerTransferRequiredError(
          "Transfer ownership before leaving the family"
        );
      }
      await this.deactivate(tx, familyId, profileId);
      // A dissolved Family has no Owner to revoke its invites, so an invite
      // already sent must not let anyone in to read its history.
      if (members.length === 1) {
        await this.members.revokeOpenInvites(tx, familyId, this.clock.now());
      }
    });
  }
}

@Injectable()
export class TransferOwnershipUseCase extends MembershipChange {
  async execute(profileId: string, familyId: string, newOwnerId: string) {
    if (newOwnerId === profileId) throw new ValidationError();
    return this.change(familyId, async (tx, members) => {
      requireOwner(members, profileId);
      requireMember(members, newOwnerId);
      await this.members.setRole(tx, familyId, profileId, "MEMBER");
      await this.members.setRole(tx, familyId, newOwnerId, "OWNER");
      await this.revokeInvitesOf(tx, familyId, profileId);
    });
  }
}

@Injectable()
export class RemoveMemberUseCase extends MembershipChange {
  async execute(profileId: string, familyId: string, memberId: string) {
    // The Owner cannot remove themselves; leaving has its own rules.
    if (memberId === profileId) throw new ValidationError();
    return this.change(familyId, async (tx, members) => {
      requireOwner(members, profileId);
      requireMember(members, memberId);
      await this.deactivate(tx, familyId, memberId);
    });
  }
}
