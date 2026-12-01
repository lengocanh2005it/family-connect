import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  CommentRecord,
  CommentRepository,
  NewComment,
} from "../application/comment.repository.js";
import type { FeedPosition } from "../domain/feed-cursor.js";

const COMMENT_SELECT = {
  id: true,
  moment_id: true,
  author_id: true,
  request_id: true,
  body: true,
  created_at: true,
  updated_at: true,
  deleted_at: true,
} as const satisfies Prisma.MomentCommentSelect;

type CommentRow = Prisma.MomentCommentGetPayload<{
  select: typeof COMMENT_SELECT;
}>;

function toRecord(row: CommentRow): CommentRecord {
  return {
    id: row.id,
    momentId: row.moment_id,
    authorId: row.author_id,
    requestId: row.request_id,
    body: row.body,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    deletedAt: row.deleted_at,
  };
}

// A live comment on a live moment whose family `userId` is an active member of.
const visibleTo = (userId: string) =>
  ({
    deleted_at: null,
    moment: {
      deleted_at: null,
      family: {
        family_members: { some: { user_id: userId, status: "ACTIVE" } },
      },
    },
  }) satisfies Prisma.MomentCommentWhereInput;

@Injectable()
export class PrismaCommentRepository extends CommentRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  private client(transaction?: TransactionContext) {
    return transaction
      ? (transaction as unknown as Prisma.TransactionClient)
      : this.prisma;
  }

  async insertOnce(comment: NewComment, transaction?: TransactionContext) {
    const client = this.client(transaction);
    const key = { author_id: comment.authorId, request_id: comment.requestId };
    // ON CONFLICT DO NOTHING: a concurrent duplicate inserts nothing and then
    // reads the row the first request committed.
    const { count } = await client.momentComment.createMany({
      data: [
        {
          id: comment.id,
          moment_id: comment.momentId,
          ...key,
          body: comment.body,
          created_at: comment.createdAt,
          updated_at: comment.createdAt,
        },
      ],
      skipDuplicates: true,
    });
    const row = await client.momentComment.findUniqueOrThrow({
      where: { author_id_request_id: key },
      select: COMMENT_SELECT,
    });
    return { comment: toRecord(row), created: count === 1 };
  }

  async listForMoment(
    momentId: string,
    userId: string,
    after: FeedPosition | null,
    limit: number
  ) {
    const rows = await this.prisma.momentComment.findMany({
      where: {
        moment_id: momentId,
        ...visibleTo(userId),
        ...(after && {
          OR: [
            { created_at: { gt: after.createdAt } },
            { created_at: after.createdAt, id: { gt: after.id } },
          ],
        }),
      },
      orderBy: [{ created_at: "asc" }, { id: "asc" }],
      take: limit,
      select: COMMENT_SELECT,
    });
    return rows.map(toRecord);
  }

  async findForActiveMember(
    commentId: string,
    momentId: string,
    userId: string
  ) {
    const row = await this.prisma.momentComment.findFirst({
      where: { id: commentId, moment_id: momentId, ...visibleTo(userId) },
      select: COMMENT_SELECT,
    });
    return row ? toRecord(row) : null;
  }

  async updateBody(commentId: string, body: string, at: Date) {
    const { count } = await this.prisma.momentComment.updateMany({
      where: { id: commentId, deleted_at: null },
      data: { body, updated_at: at },
    });
    if (count === 0) return null;
    const row = await this.prisma.momentComment.findUniqueOrThrow({
      where: { id: commentId },
      select: COMMENT_SELECT,
    });
    return toRecord(row);
  }

  async softDelete(
    commentId: string,
    at: Date,
    transaction?: TransactionContext
  ) {
    const { count } = await this.client(transaction).momentComment.updateMany({
      where: { id: commentId, deleted_at: null },
      data: { deleted_at: at },
    });
    return count === 1;
  }
}
