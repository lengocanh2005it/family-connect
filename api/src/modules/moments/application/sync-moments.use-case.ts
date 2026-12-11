import { Injectable } from "@nestjs/common";
import { SyncCursors, type SyncPage } from "../../../shared/sync-cursor.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { MomentChangesRepository } from "./moment-changes.repository.js";
import type { MomentRecord } from "./moment.repository.js";

/**
 * GET /families/:id/moments/changes (W3-B6). Only an active member may sync,
 * checked before the cursor is decoded, so an outsider gets 404 whatever
 * cursor it sends.
 */
@Injectable()
export class SyncMomentsUseCase {
  constructor(
    private readonly access: FamilyAccessPolicy,
    private readonly changes: MomentChangesRepository,
    private readonly cursors: SyncCursors
  ) {}

  async execute(
    callerId: string,
    familyId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<MomentRecord>> {
    // Scope to the stored id: the path id may differ in case.
    const { id } = await this.access.getFamilyForActiveMember(
      callerId,
      familyId
    );
    return this.cursors.read(`moments:${id}`, query, (after, take) =>
      this.changes.listChanges(id, after, take)
    );
  }
}
