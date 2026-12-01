import { Injectable } from "@nestjs/common";
import {
  DEFAULT_SYNC_LIMIT,
  SyncCursors,
  SyncPage,
} from "../../../shared/sync-cursor.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import {
  MemberChange,
  MemberChangesRepository,
} from "./member-changes.repository.js";

/** Member changes and tombstones since a cursor (W3-B6, F21). */
@Injectable()
export class SyncFamilyMembersUseCase {
  constructor(
    private readonly members: MemberChangesRepository,
    private readonly access: FamilyAccessPolicy,
    private readonly cursors: SyncCursors
  ) {}

  async execute(
    callerId: string,
    familyId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<MemberChange>> {
    // Access first: an outsider gets 404 whatever cursor it sends.
    await this.access.getFamilyForActiveMember(callerId, familyId);
    const stream = `members:${familyId}`;
    const after = await this.cursors.decode(stream, query.since);
    const limit = query.limit ?? DEFAULT_SYNC_LIMIT;
    const rows = await this.members.listMemberChanges(
      familyId,
      after,
      limit + 1
    );
    return this.cursors.page(stream, after, rows, limit);
  }
}
