import { Injectable, Logger } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  GoneError,
  NotFoundError,
} from "../../../shared/domain-error.js";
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
  /** Natural idempotency key (#333); null or absent for an old build. */
  clientCommentId?: string | null;
}

export class ClientCommentIdReusedError extends ConflictError {
  readonly code = "CLIENT_COMMENT_ID_REUSED";

  constructor() {
    super("clientCommentId was already used for a different comment");
  }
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
      clientCommentId: command.clientCommentId ?? null,
      body,
      now,
    });

    // A retry must return the original, never a second row or a new notification.
    if (!comment.created) {
      const stored = comment.comment;
      // A deleted comment is not revived by a late retry. 410, not 404: the
      // Moment still exists, and the app must not evict it.
      if (stored.deletedAt !== null) {
        throw new GoneError("This comment was deleted");
      }
      if (stored.momentId !== moment.id || stored.body !== body) {
        throw new ClientCommentIdReusedError();
      }
      return stored;
    }

    await this.announce(moment, comment.comment);
    return comment.comment;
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
