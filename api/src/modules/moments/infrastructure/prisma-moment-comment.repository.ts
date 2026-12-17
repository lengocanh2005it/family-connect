import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { encodeCursor } from "../domain/moment-rules.js";
import {
  type CommentPage,
  type CommentRecord,
  type CommentWithFamily,
  type CreateCommentData,
  type CursorPaginationOptions,
  type StoredComment,
  MomentCommentRepository,
} from "../application/moment.repository.js";

const commentInclude = {
  author: {
    select: {
      id: true,
      display_name: true,
      avatar_path: true,
    },
  },
} satisfies Prisma.MomentCommentInclude;

type PrismaCommentWithAuthor = Prisma.MomentCommentGetPayload<{
  include: typeof commentInclude;
}>;

function mapComment(raw: PrismaCommentWithAuthor): CommentRecord {
  return {
    id: raw.id,
    momentId: raw.moment_id,
    authorId: raw.author_id,
    author: {
      id: raw.author.id,
      displayName: raw.author.display_name,
      avatarPath: raw.author.avatar_path,
    },
    body: raw.body,
    createdAt: raw.created_at,
    updatedAt: raw.updated_at,
    deletedAt: raw.deleted_at,
  };
}

@Injectable()
export class PrismaMomentCommentRepository implements MomentCommentRepository {
  constructor(private readonly prisma: PrismaService) {}

  async create(data: CreateCommentData): Promise<StoredComment> {
    const fields = {
      moment_id: data.momentId,
      author_id: data.authorId,
      client_comment_id: data.clientCommentId,
      body: data.body,
      created_at: data.now,
      updated_at: data.now,
    };
    // An old build sends no key: no unique index applies to a null key.
    if (data.clientCommentId === null) {
      const created = await this.prisma.momentComment.create({
        data: { id: data.id, ...fields },
        include: commentInclude,
      });
      return { comment: mapComment(created), created: true };
    }
    // UNIQUE(author_id, client_comment_id) decides, so a duplicate never
    // overwrites the stored comment.
    const { count } = await this.prisma.momentComment.createMany({
      data: { id: data.id, ...fields },
      skipDuplicates: true,
    });
    const row = await this.prisma.momentComment.findUniqueOrThrow({
      where: {
        author_id_client_comment_id: {
          author_id: data.authorId,
          client_comment_id: data.clientCommentId,
        },
      },
      include: commentInclude,
    });
    return { comment: mapComment(row), created: count === 1 };
  }

  async findByIdForActiveMember(
    commentId: string,
    callerId: string
  ): Promise<CommentWithFamily | null> {
    const raw = await this.prisma.momentComment.findFirst({
      where: {
        id: commentId,
        deleted_at: null,
        moment: {
          deleted_at: null,
          family: {
            family_members: {
              some: {
                user_id: callerId,
                status: "ACTIVE",
              },
            },
          },
        },
      },
      include: {
        ...commentInclude,
        moment: {
          select: { family_id: true },
        },
      },
    });
    if (!raw) return null;
    return {
      ...mapComment(raw),
      familyId: raw.moment.family_id,
    };
  }

  async update(
    commentId: string,
    body: string,
    updatedAt: Date
  ): Promise<CommentRecord> {
    const updated = await this.prisma.momentComment.update({
      where: { id: commentId },
      data: { body, updated_at: updatedAt },
      include: commentInclude,
    });
    return mapComment(updated);
  }

  async softDelete(commentId: string, deletedAt: Date): Promise<void> {
    await this.prisma.momentComment.update({
      where: { id: commentId },
      data: { deleted_at: deletedAt },
    });
  }

  async listByMoment(
    momentId: string,
    options: CursorPaginationOptions
  ): Promise<CommentPage> {
    const where: Prisma.MomentCommentWhereInput = {
      moment_id: momentId,
      deleted_at: null,
      ...(options.cursor
        ? {
            OR: [
              { created_at: { gt: options.cursor.createdAt } },
              {
                created_at: options.cursor.createdAt,
                id: { gt: options.cursor.id },
              },
            ],
          }
        : {}),
    };

    const rows = await this.prisma.momentComment.findMany({
      where,
      orderBy: [{ created_at: "asc" }, { id: "asc" }],
      take: options.limit + 1,
      include: commentInclude,
    });

    const hasMore = rows.length > options.limit;
    const slice = hasMore ? rows.slice(0, options.limit) : rows;
    const last = slice[slice.length - 1];

    return {
      items: slice.map(mapComment),
      nextCursor:
        hasMore && last ? encodeCursor(last.created_at, last.id) : null,
    };
  }
}
