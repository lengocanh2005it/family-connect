import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ForbiddenError, NotFoundError } from "../../../shared/domain-error.js";
import { MomentCommentRepository } from "./moment.repository.js";

export interface DeleteCommentCommand {
  callerId: string;
  commentId: string;
}

@Injectable()
export class DeleteCommentUseCase {
  constructor(
    private readonly comments: MomentCommentRepository,
    private readonly clock: Clock
  ) {}

  async execute(command: DeleteCommentCommand): Promise<void> {
    const existing = await this.comments.findByIdForActiveMember(
      command.commentId,
      command.callerId
    );
    if (!existing) {
      throw new NotFoundError("Not found");
    }
    if (existing.authorId !== command.callerId) {
      throw new ForbiddenError("Only the author can delete this comment");
    }

    await this.comments.softDelete(command.commentId, this.clock.now());
  }
}
