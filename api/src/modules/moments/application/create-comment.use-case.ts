import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { NotFoundError } from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { normalizeCommentBody } from "../domain/moment-rules.js";
import {
  type CommentAddedNotification,
  MomentNotificationPort,
} from "./moment-notification.port.js";
import {
  type CommentRecord,
  MomentCommentRepository,
  MomentRepository,
} from "./moment.repository.js";

export interface CreateCommentCommand {
  callerId: string;
  momentId: string;
  body: string;
}

@Injectable()
export class CreateCommentUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly comments: MomentCommentRepository,
    private readonly notifications: MomentNotificationPort,
    private readonly clock: Clock,
    private readonly idGen: IdGenerator
  ) {}

  async execute(command: CreateCommentCommand): Promise<CommentRecord> {
    const moment = await this.moments.findByIdForActiveMember(
      command.momentId,
      command.callerId
    );
    if (!moment) {
      throw new NotFoundError("Not found");
    }

    const body = normalizeCommentBody(command.body);
    const now = this.clock.now();

    const comment = await this.comments.create({
      id: this.idGen.next(),
      momentId: moment.id,
      authorId: command.callerId,
      body,
      now,
    });

    await this.notifyCommentAdded({
      momentId: moment.id,
      momentAuthorId: moment.authorId,
      commentId: comment.id,
      commentAuthorId: comment.authorId,
      familyId: moment.familyId,
      createdAt: comment.createdAt,
    });

    return comment;
  }

  /** Hook for [W2-B7] NotificationPort integration. */
  protected async notifyCommentAdded(
    event: CommentAddedNotification
  ): Promise<void> {
    await this.notifications.notifyCommentAdded(event);
  }
}
