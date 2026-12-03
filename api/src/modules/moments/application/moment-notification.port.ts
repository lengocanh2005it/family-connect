export interface CommentAddedNotification {
  momentId: string;
  momentAuthorId: string;
  commentId: string;
  commentAuthorId: string;
  familyId: string;
  createdAt: Date;
}

/**
 * Port for emitting Moment-related notifications.
 * Kept decoupled so [W2-B7] NotificationPort can be wired in without
 * breaking compilation before it merges.
 */
export abstract class MomentNotificationPort {
  abstract notifyCommentAdded(event: CommentAddedNotification): Promise<void>;
}

export class NoopMomentNotificationPort extends MomentNotificationPort {
  async notifyCommentAdded(_event: CommentAddedNotification): Promise<void> {
    // No-op until [W2-B7] NotificationPort is wired.
  }
}
