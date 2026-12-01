import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FeedPosition } from "../domain/feed-cursor.js";
import {
  MediaAlreadyAttachedError,
  MomentChanges,
  MomentRecord,
  MomentRepository,
  NewMoment,
} from "../application/moment.repository.js";

export const MOMENT_SELECT = {
  id: true,
  family_id: true,
  author_id: true,
  request_id: true,
  caption: true,
  place_label: true,
  lat: true,
  lon: true,
  moment_at: true,
  created_at: true,
  updated_at: true,
  deleted_at: true,
  media: { select: { media_id: true }, orderBy: { sort_order: "asc" } },
  reactions: { select: { user_id: true, reaction_type: true } },
} as const satisfies Prisma.MomentSelect;

type MomentRow = Prisma.MomentGetPayload<{ select: typeof MOMENT_SELECT }>;

export function toMomentRecord(row: MomentRow): MomentRecord {
  return {
    id: row.id,
    familyId: row.family_id,
    authorId: row.author_id,
    requestId: row.request_id,
    caption: row.caption,
    place:
      row.place_label === null
        ? null
        : { label: row.place_label, lat: row.lat, lon: row.lon },
    mediaIds: row.media.map((m) => m.media_id),
    momentAt: row.moment_at,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    deletedAt: row.deleted_at,
    reactions: row.reactions.map((r) => ({
      userId: r.user_id,
      type: r.reaction_type,
    })),
  };
}

// Every read carries the active-membership predicate, not just the use case.
const visibleTo = (userId: string) =>
  ({
    deleted_at: null,
    family: {
      family_members: { some: { user_id: userId, status: "ACTIVE" } },
    },
  }) satisfies Prisma.MomentWhereInput;

const isUniqueViolation = (error: unknown) =>
  error instanceof Prisma.PrismaClientKnownRequestError &&
  error.code === "P2002";

@Injectable()
export class PrismaMomentRepository extends MomentRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async insertOnce(moment: NewMoment) {
    const key = { author_id: moment.authorId, request_id: moment.requestId };
    try {
      return await this.prisma.$transaction(async (tx) => {
        // ON CONFLICT DO NOTHING: a concurrent duplicate waits for the first
        // insert, then inserts nothing and reads the committed row below.
        const { count } = await tx.moment.createMany({
          data: [
            {
              id: moment.id,
              family_id: moment.familyId,
              ...key,
              caption: moment.caption,
              place_label: moment.place?.label ?? null,
              lat: moment.place?.lat ?? null,
              lon: moment.place?.lon ?? null,
              moment_at: moment.momentAt,
              created_at: moment.createdAt,
              updated_at: moment.createdAt,
            },
          ],
          skipDuplicates: true,
        });
        if (count === 1) {
          await tx.momentMedia.createMany({
            data: moment.mediaIds.map((media_id, sort_order) => ({
              moment_id: moment.id,
              media_id,
              sort_order,
            })),
          });
        }
        const row = await tx.moment.findUniqueOrThrow({
          where: { author_id_request_id: key },
          select: MOMENT_SELECT,
        });
        return { moment: toMomentRecord(row), created: count === 1 };
      });
    } catch (error) {
      // moment_media.media_id is unique: the photo is on another moment.
      if (isUniqueViolation(error)) throw new MediaAlreadyAttachedError();
      throw error;
    }
  }

  async findByMedia(mediaId: string) {
    const link = await this.prisma.momentMedia.findUnique({
      where: { media_id: mediaId },
      select: { moment: { select: { family_id: true, deleted_at: true } } },
    });
    if (!link) return null;
    return {
      familyId: link.moment.family_id,
      deleted: link.moment.deleted_at !== null,
    };
  }

  async findForActiveMember(momentId: string, userId: string) {
    const row = await this.prisma.moment.findFirst({
      where: { id: momentId, ...visibleTo(userId) },
      select: MOMENT_SELECT,
    });
    return row ? toMomentRecord(row) : null;
  }

  async listFeed(
    familyId: string,
    userId: string,
    before: FeedPosition | null,
    limit: number
  ) {
    const rows = await this.prisma.moment.findMany({
      where: {
        family_id: familyId,
        ...visibleTo(userId),
        ...(before && {
          OR: [
            { created_at: { lt: before.createdAt } },
            { created_at: before.createdAt, id: { lt: before.id } },
          ],
        }),
      },
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      take: limit,
      select: MOMENT_SELECT,
    });
    return rows.map(toMomentRecord);
  }

  async update(momentId: string, changes: MomentChanges, at: Date) {
    const place =
      changes.place === undefined
        ? {}
        : {
            place_label: changes.place?.label ?? null,
            lat: changes.place?.lat ?? null,
            lon: changes.place?.lon ?? null,
          };
    const { count } = await this.prisma.moment.updateMany({
      where: { id: momentId, deleted_at: null },
      data: {
        caption: changes.caption,
        moment_at: changes.momentAt,
        ...place,
        updated_at: at,
      },
    });
    if (count === 0) return null;
    const row = await this.prisma.moment.findUniqueOrThrow({
      where: { id: momentId },
      select: MOMENT_SELECT,
    });
    return toMomentRecord(row);
  }

  async softDelete(
    momentId: string,
    at: Date,
    transaction?: TransactionContext
  ) {
    const client = transaction
      ? (transaction as unknown as Prisma.TransactionClient)
      : this.prisma;
    const { count } = await client.moment.updateMany({
      where: { id: momentId, deleted_at: null },
      data: { deleted_at: at },
    });
    return count === 1;
  }
}
