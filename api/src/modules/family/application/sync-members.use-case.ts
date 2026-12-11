import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import { SyncCursors, type SyncPage } from "../../../shared/sync-cursor.js";
import { ActiveMembershipReader } from "./active-membership.reader.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import {
  MemberChange,
  MemberChangesRepository,
} from "./member-changes.repository.js";

/**
 * GET /families/:id/members/changes (W3-B6). Only an active member may sync,
 * checked before the cursor is decoded, so an outsider gets 404 whatever
 * cursor it sends.
 */
@Injectable()
export class SyncMembersUseCase {
  constructor(
    private readonly access: FamilyAccessPolicy,
    private readonly memberships: ActiveMembershipReader,
    private readonly changes: MemberChangesRepository,
    private readonly cursors: SyncCursors
  ) {}

  async execute(
    callerId: string,
    familyId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<MemberChange>> {
    // Scope to the stored id: the path id may differ in case.
    const { id } = await this.access.getFamilyForActiveMember(
      callerId,
      familyId
    );
    const memberSince = await this.memberships.activeSince(id, callerId);
    if (memberSince === null) throw new NotFoundError("Not found");
    return this.cursors.read(`members:${id}`, query, (after, take) =>
      this.changes.listChanges(id, after, take, memberSince)
    );
  }
}
