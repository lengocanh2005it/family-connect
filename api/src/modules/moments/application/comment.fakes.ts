/** In-memory comments for unit tests; visibility follows InMemoryMoments. */
import type { FeedPosition } from "../domain/feed-cursor.js";
import {
  CommentRecord,
  CommentRepository,
  NewComment,
} from "./comment.repository.js";
import type { InMemoryMoments } from "./moment.fakes.js";

export class InMemoryComments extends CommentRepository {
  readonly rows: CommentRecord[] = [];

  constructor(private readonly moments: InMemoryMoments) {
    super();
  }

  insertOnce(comment: NewComment) {
    const existing = this.rows.find(
      (c) =>
        c.authorId === comment.authorId && c.requestId === comment.requestId
    );
    if (existing) return Promise.resolve({ comment: existing, created: false });
    const row = { ...comment, updatedAt: comment.createdAt, deletedAt: null };
    this.rows.push(row);
    return Promise.resolve({ comment: row, created: true });
  }

  async listForMoment(
    momentId: string,
    userId: string,
    after: FeedPosition | null,
    limit: number
  ) {
    if (!(await this.moments.findForActiveMember(momentId, userId))) return [];
    const key = (c: { createdAt: Date; id: string }) =>
      `${c.createdAt.toISOString()}|${c.id}`;
    return this.rows
      .filter((c) => c.momentId === momentId && !c.deletedAt)
      .filter((c) => !after || key(c) > key(after))
      .sort((a, b) => (key(a) < key(b) ? -1 : 1))
      .slice(0, limit);
  }

  async findForActiveMember(
    commentId: string,
    momentId: string,
    userId: string
  ) {
    if (!(await this.moments.findForActiveMember(momentId, userId))) {
      return null;
    }
    const row = this.rows.find(
      (c) => c.id === commentId && c.momentId === momentId && !c.deletedAt
    );
    return row ?? null;
  }

  updateBody(commentId: string, body: string, at: Date) {
    const row = this.rows.find((c) => c.id === commentId && !c.deletedAt);
    if (row) Object.assign(row, { body, updatedAt: at });
    return Promise.resolve(row ?? null);
  }

  softDelete(commentId: string, at: Date) {
    const row = this.rows.find((c) => c.id === commentId && !c.deletedAt);
    if (row) row.deletedAt = at;
    return Promise.resolve(row !== undefined);
  }
}
