import { Injectable } from "@nestjs/common";
import { ValidationError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { decodeFeedCursor, encodeFeedCursor } from "../domain/feed-cursor.js";
import { MomentRecord, MomentRepository } from "./moment.repository.js";

export const DEFAULT_FEED_PAGE = 20;
export const MAX_FEED_PAGE = 50;

export type FeedPage = { items: MomentRecord[]; nextCursor: string | null };

/** W2-T4 (F11): the family feed, newest first, one cursor page at a time. */
@Injectable()
export class ListFeedUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository
  ) {}

  async execute(
    callerId: string,
    familyId: string,
    query: { cursor?: string; limit?: number }
  ): Promise<FeedPage> {
    // Access first: an outsider gets 404 whatever cursor it sends.
    await this.familyAccess.getFamilyForActiveMember(callerId, familyId);
    const before =
      query.cursor === undefined ? null : decodeFeedCursor(query.cursor);
    if (query.cursor !== undefined && before === null) {
      throw new ValidationError("Invalid cursor");
    }
    const limit = query.limit ?? DEFAULT_FEED_PAGE;
    // One extra row tells whether an older page exists.
    const rows = await this.moments.listFeed(
      familyId,
      callerId,
      before,
      limit + 1
    );
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    return {
      items,
      nextCursor: rows.length > limit && last ? encodeFeedCursor(last) : null,
    };
  }
}

/** One moment, for the detail screen. 404 once it is deleted. */
@Injectable()
export class GetMomentUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository
  ) {}

  execute(callerId: string, momentId: string): Promise<MomentRecord> {
    return this.familyAccess.requireAccessible(
      this.moments.findForActiveMember(momentId, callerId)
    );
  }
}
