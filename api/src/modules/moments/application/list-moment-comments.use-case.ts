import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import {
  DEFAULT_PAGE_LIMIT,
  MAX_PAGE_LIMIT,
  decodeCursor,
} from "../domain/moment-rules.js";
import {
  type CommentPage,
  MomentCommentRepository,
  MomentRepository,
} from "./moment.repository.js";

export interface ListMomentCommentsQuery {
  callerId: string;
  momentId: string;
  cursor?: string;
  limit?: number;
}

@Injectable()
export class ListMomentCommentsUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly comments: MomentCommentRepository
  ) {}

  async execute(query: ListMomentCommentsQuery): Promise<CommentPage> {
    const moment = await this.moments.findByIdForActiveMember(
      query.momentId,
      query.callerId
    );
    if (!moment) {
      throw new NotFoundError("Not found");
    }

    const limit = Math.min(
      Math.max(query.limit ?? DEFAULT_PAGE_LIMIT, 1),
      MAX_PAGE_LIMIT
    );
    const cursor = query.cursor ? decodeCursor(query.cursor) : undefined;

    return this.comments.listByMoment(moment.id, { cursor, limit });
  }
}
