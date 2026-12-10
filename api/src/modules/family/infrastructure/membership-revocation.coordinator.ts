import { Injectable } from "@nestjs/common";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import { ChatRepository } from "../../chat/application/chat.repository.js";
import { LocationShareRepository } from "../../location/application/location-share.repository.js";
import { MembershipReactivationPort } from "../application/membership-reactivation.port.js";
import { MembershipRevocationPort } from "../application/membership-revocation.port.js";

/**
 * Cross-module revocation coordinator (#30 review): Family lifecycle code calls
 * only this application port; each module's own repository port performs its
 * part on the caller's transaction, so everything commits or rolls back together.
 */
@Injectable()
export class MembershipRevocationCoordinator
  extends MembershipRevocationPort
  implements MembershipReactivationPort
{
  constructor(
    private readonly location: LocationShareRepository,
    private readonly chat: ChatRepository
  ) {
    super();
  }

  async revoke(
    tx: TransactionContext,
    familyId: string,
    profileId: string,
    at: Date
  ): Promise<void> {
    await this.location.revokeActiveSharesForMember(
      tx,
      familyId,
      profileId,
      at
    );
    await this.location.removeMemberFromRecipients(tx, familyId, profileId);
    await this.chat.markLeftForFamily(tx, familyId, profileId, at);
  }

  async reactivate(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void> {
    await this.chat.restoreGroupMembership(tx, familyId, profileId);
  }
}
