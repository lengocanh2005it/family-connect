import { Injectable } from "@nestjs/common";
import { FamilyMemberStatus } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { FamilyLifecycleRepository } from "../../family/application/family-lifecycle.repository.js";
import {
  type CreateMediaObjectInput,
  MediaRepository,
} from "../application/media.repository.js";
import type { MediaObjectRecord } from "../domain/media-object.js";

function toRecord(raw: {
  id: string;
  family_id: string;
  uploader_id: string;
  storage_path: string;
  mime_type: string;
  size_bytes: number;
  created_at: Date;
}): MediaObjectRecord {
  return {
    id: raw.id,
    familyId: raw.family_id,
    uploaderId: raw.uploader_id,
    storagePath: raw.storage_path,
    mimeType: raw.mime_type,
    sizeBytes: raw.size_bytes,
    createdAt: raw.created_at,
  };
}

@Injectable()
export class PrismaMediaRepository extends MediaRepository {
  constructor(
    private readonly prisma: PrismaService,
    private readonly cleanupTasks: FamilyLifecycleRepository
  ) {
    super();
  }

  async create(input: CreateMediaObjectInput): Promise<MediaObjectRecord> {
    const created = await this.prisma.mediaObject.create({
      data: {
        id: input.id,
        family_id: input.familyId,
        uploader_id: input.uploaderId,
        storage_path: input.storagePath,
        mime_type: input.mimeType,
        size_bytes: input.sizeBytes,
      },
    });
    return toRecord(created);
  }

  async findForActiveMember(
    mediaId: string,
    callerId: string
  ): Promise<MediaObjectRecord | null> {
    const found = await this.prisma.mediaObject.findFirst({
      where: {
        id: mediaId,
        family: {
          family_members: {
            some: {
              user_id: callerId,
              status: FamilyMemberStatus.ACTIVE,
            },
          },
        },
      },
    });
    return found ? toRecord(found) : null;
  }

  async isAttachedToMoment(mediaId: string): Promise<boolean> {
    const count = await this.prisma.momentMedia.count({
      where: { media_id: mediaId, moment: { deleted_at: null } },
    });
    return count > 0;
  }

  async isOwnedBy(
    mediaId: string,
    uploaderId: string,
    familyId: string
  ): Promise<boolean> {
    const count = await this.prisma.mediaObject.count({
      where: { id: mediaId, uploader_id: uploaderId, family_id: familyId },
    });
    return count === 1;
  }

  async findOrphansCreatedBefore(createdBefore: Date, limit: number) {
    const rows = await this.prisma.$queryRaw<MediaObjectRecord[]>`
      SELECT
        mo.id,
        mo.family_id AS "familyId",
        mo.uploader_id AS "uploaderId",
        mo.storage_path AS "storagePath",
        mo.mime_type AS "mimeType",
        mo.size_bytes AS "sizeBytes",
        mo.created_at AS "createdAt"
      FROM media_objects mo
      WHERE mo.created_at < ${createdBefore}
        AND NOT EXISTS (
          SELECT 1 FROM moment_media mm WHERE mm.media_id = mo.id
        )
        AND NOT EXISTS (
          SELECT 1 FROM messages m WHERE m.media_id = mo.id
        )
      ORDER BY mo.created_at ASC, mo.id ASC
      LIMIT ${limit}
    `;
    return rows.map((row) => ({
      ...row,
      createdAt: new Date(row.createdAt),
    }));
  }

  async deleteOrphansCreatedBefore(
    mediaIds: readonly string[],
    createdBefore: Date
  ) {
    if (mediaIds.length === 0) return 0;

    return this.prisma.$transaction(async (transaction) => {
      const locked = await transaction.$queryRaw<
        Array<{ id: string; family_id: string; storage_path: string }>
      >`
        SELECT mo.id, mo.family_id, mo.storage_path
        FROM media_objects mo
        WHERE mo.id = ANY(${[...mediaIds]}::uuid[])
          AND mo.created_at < ${createdBefore}
        FOR UPDATE OF mo
      `;
      if (locked.length === 0) return 0;

      const lockedIds = locked.map((row) => row.id);
      const eligible = await transaction.$queryRaw<
        Array<{ id: string; family_id: string; storage_path: string }>
      >`
        SELECT mo.id, mo.family_id, mo.storage_path
        FROM media_objects mo
        WHERE mo.id = ANY(${lockedIds}::uuid[])
          AND NOT EXISTS (
            SELECT 1 FROM moment_media mm WHERE mm.media_id = mo.id
          )
          AND NOT EXISTS (
            SELECT 1 FROM messages m WHERE m.media_id = mo.id
          )
      `;
      if (eligible.length === 0) return 0;

      const ids = eligible.map((row) => row.id);
      await this.cleanupTasks.createCleanupTasks(
        transaction as never,
        eligible.map((row) => ({
          dedupKey: `media:orphan:${row.id}`,
          kind: "MEDIA_DELETE" as const,
          familyId: row.family_id,
          storagePath: row.storage_path,
        }))
      );
      const { count } = await transaction.mediaObject.deleteMany({
        where: { id: { in: ids } },
      });
      return count;
    });
  }
}
