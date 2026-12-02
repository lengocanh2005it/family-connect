import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ForbiddenError, NotFoundError } from "../../../shared/domain-error.js";
import { normalizeCommentBody } from "../domain/moment-rules.js";
import {
  type CommentRecord,
  MomentCommentRepository,
} from "./moment.repository.js";

export interface UpdateCommentCommand {
  callerId: string;
  commentId: string;
  body: string;
}

@Injectable()
export class UpdateCommentUseCase {
  constructor(
    private readonly comments: MomentCommentRepository,
    private readonly clock: Clock
  ) {}

  async execute(command: UpdateCommentCommand): Promise<CommentRecord> {
    const existing = await this.comments.findByIdForActiveMember(
      command.commentId,
      command.callerId
    );
    if (!existing) {
      throw new NotFoundError("Not found");
    }
    if (existing.authorId !== command.callerId) {
      throw new ForbiddenError("Only the author can edit this comment");
    }

    const body = normalizeCommentBody(command.body);
    return this.comments.update(command.commentId, body, this.clock.now());
  }
}
