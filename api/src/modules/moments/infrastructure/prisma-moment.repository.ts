import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { encodeCursor } from "../domain/moment-rules.js";
import { summarizeReactions } from "../domain/reaction.js";
import {
  type CreateMomentData,
  type CursorPaginationOptions,
  type MediaObjectOwnership,
  type MomentPage,
  type MomentRecord,
  MomentRepository,
  type UpdateMomentData,
} from "../application/moment.repository.js";

export const momentInclude = {
  author: {
    select: {
      id: true,
      display_name: true,
      avatar_path: true,
    },
  },
  media: {
    orderBy: { sort_order: "asc" as const },
    select: {
      sort_order: true,
      media: {
        select: {
          id: true,
          mime_type: true,
          size_bytes: true,
        },
      },
    },
  },
  // Every reaction row of the moment: at most one per family member, so the
  // counts and the viewer's own reaction come from this one include.
  reactions: {
    select: { user_id: true, type: true },
  },
  _count: {
    select: {
      comments: {
        where: { deleted_at: null },
      },
    },
  },
} satisfies Prisma.MomentInclude;

type PrismaMomentWithRelations = Prisma.MomentGetPayload<{
  include: typeof momentInclude;
}>;

/** viewerId: the member the record is read for (fills myReaction). */
export function mapMoment(
  raw: PrismaMomentWithRelations,
  viewerId: string
): MomentRecord {
  const reactions = summarizeReactions(
    raw.reactions.map((r) => ({ userId: r.user_id, type: r.type })),
    viewerId
  );
  return {
    id: raw.id,
    familyId: raw.family_id,
    authorId: raw.author_id,
    requestId: raw.request_id,
    author: {
      id: raw.author.id,
      displayName: raw.author.display_name,
      avatarPath: raw.author.avatar_path,
    },
    caption: raw.caption,
    placeName: raw.place_label,
    lat: raw.lat,
    lon: raw.lon,
    momentAt: raw.moment_at,
    createdAt: raw.created_at,
    updatedAt: raw.updated_at,
    deletedAt: raw.deleted_at,
    media: raw.media.map((m) => ({
      id: m.media.id,
      mimeType: m.media.mime_type,
      sizeBytes: m.media.size_bytes,
      sortOrder: m.sort_order,
    })),
    commentCount: raw._count.comments,
    reactionCounts: reactions.counts,
    myReaction: reactions.mine,
  };
}

@Injectable()
export class PrismaMomentRepository implements MomentRepository {
  constructor(private readonly prisma: PrismaService) {}

  async findByAuthorAndRequestId(
    authorId: string,
    requestId: string
  ): Promise<MomentRecord | null> {
    const raw = await this.prisma.moment.findUnique({
      where: {
        author_id_request_id: {
          author_id: authorId,
          request_id: requestId,
        },
      },
      include: momentInclude,
    });
    return raw ? mapMoment(raw, authorId) : null;
  }

  async findMediaObjectsByIds(
    mediaIds: readonly string[]
  ): Promise<MediaObjectOwnership[]> {
    if (mediaIds.length === 0) return [];
    const rows = await this.prisma.mediaObject.findMany({
      where: { id: { in: [...mediaIds] } },
      select: {
        id: true,
        family_id: true,
        uploader_id: true,
        mime_type: true,
        size_bytes: true,
      },
    });
    return rows.map((r) => ({
      id: r.id,
      familyId: r.family_id,
      uploaderId: r.uploader_id,
      mimeType: r.mime_type,
      sizeBytes: r.size_bytes,
    }));
  }

  async create(data: CreateMomentData): Promise<MomentRecord> {
    try {
      const created = await this.prisma.$transaction(async (tx) => {
        return tx.moment.create({
          data: {
            id: data.id,
            family_id: data.familyId,
            author_id: data.authorId,
            request_id: data.requestId,
            caption: data.caption,
            place_label: data.placeName,
            lat: data.lat,
            lon: data.lon,
            moment_at: data.momentAt,
            created_at: data.now,
            updated_at: data.now,
            media:
              data.mediaIds.length > 0
                ? {
                    create: data.mediaIds.map((mediaId, index) => ({
                      media_id: mediaId,
                      sort_order: index,
                    })),
                  }
                : undefined,
          },
          include: momentInclude,
        });
      });
      return mapMoment(created, data.authorId);
    } catch (error) {
      if (
        error instanceof Prisma.PrismaClientKnownRequestError &&
        error.code === "P2002"
      ) {
        throw new Error("REQUEST_ID_CONFLICT");
      }
      throw error;
    }
  }

  async findByIdForActiveMember(
    momentId: string,
    callerId: string
  ): Promise<MomentRecord | null> {
    const raw = await this.prisma.moment.findFirst({
      where: {
        id: momentId,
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
      include: momentInclude,
    });
    return raw ? mapMoment(raw, callerId) : null;
  }

  async update(
    momentId: string,
    data: UpdateMomentData
  ): Promise<MomentRecord> {
    const updated = await this.prisma.moment.update({
      where: { id: momentId },
      data: {
        ...(data.caption !== undefined ? { caption: data.caption } : {}),
        ...(data.placeName !== undefined
          ? { place_label: data.placeName }
          : {}),
        ...(data.lat !== undefined ? { lat: data.lat } : {}),
        ...(data.lon !== undefined ? { lon: data.lon } : {}),
        ...(data.momentAt !== undefined ? { moment_at: data.momentAt } : {}),
        updated_at: data.updatedAt,
      },
      include: momentInclude,
    });
    // Only the author edits a moment (UpdateMomentUseCase), so the author is
    // the viewer of the returned record.
    return mapMoment(updated, updated.author_id);
  }

  async softDelete(momentId: string, deletedAt: Date): Promise<void> {
    await this.prisma.moment.update({
      where: { id: momentId },
      data: { deleted_at: deletedAt },
    });
  }

  async listByFamily(
    familyId: string,
    options: CursorPaginationOptions,
    viewerId: string
  ): Promise<MomentPage> {
    const where: Prisma.MomentWhereInput = {
      family_id: familyId,
      deleted_at: null,
      ...(options.cursor
        ? {
            OR: [
              { created_at: { lt: options.cursor.createdAt } },
              {
                created_at: options.cursor.createdAt,
                id: { lt: options.cursor.id },
              },
            ],
          }
        : {}),
    };

    const rows = await this.prisma.moment.findMany({
      where,
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      take: options.limit + 1,
      include: momentInclude,
    });

    const hasMore = rows.length > options.limit;
    const slice = hasMore ? rows.slice(0, options.limit) : rows;
    const last = slice[slice.length - 1];

    return {
      items: slice.map((row) => mapMoment(row, viewerId)),
      nextCursor:
        hasMore && last ? encodeCursor(last.created_at, last.id) : null,
    };
  }
}
