import { Injectable, Logger } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { NotFoundError } from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import { HintPublisher } from "../../realtime/application/hint-publisher.js";
import { normalizeCommentBody } from "../domain/moment-rules.js";
import {
  type CommentRecord,
  type MomentRecord,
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
    private readonly notifications: NotificationPort,
    private readonly hints: HintPublisher,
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

    await this.announce(moment, comment);

    return comment;
  }

  /**
   * Inbox rows and hints for a comment that is already committed. Best effort,
   * like chat: a failure here is logged and the comment still succeeds.
   */
  private async announce(
    moment: MomentRecord,
    comment: CommentRecord
  ): Promise<void> {
    try {
      const notified = await this.notifications.notify({
        type: "COMMENT_ADDED",
        familyId: moment.familyId,
        actorId: comment.authorId,
        entityId: comment.id,
        parentId: moment.id,
        recipientIds: [moment.authorId],
        occurredAt: comment.createdAt,
      });
      await Promise.all(
        notified.map(({ recipientId, notificationId }) =>
          this.hints.publishToProfiles([recipientId], {
            type: "notification.created",
            notificationId,
            occurredAt: comment.createdAt,
          })
        )
      );
    } catch (error) {
      this.logger.error(`Comment ${comment.id}: notification failed`, error);
    }
  }

  private readonly logger = new Logger(CreateCommentUseCase.name);
}
