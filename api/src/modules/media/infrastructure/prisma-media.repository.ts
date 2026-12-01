import { Injectable } from "@nestjs/common";
import type { Media } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { ImageMimeType } from "../domain/image-type.js";
import {
  MediaRecord,
  MediaRepository,
  NewMedia,
  OrphanMediaStore,
} from "../application/media.ports.js";

function toRecord(row: Media): MediaRecord {
  return {
    id: row.id,
    familyId: row.family_id,
    uploaderId: row.uploader_id,
    storageKey: row.storage_key,
    mimeType: row.mime_type as ImageMimeType,
    sizeBytes: row.size_bytes,
    width: row.width,
    height: row.height,
    createdAt: row.created_at,
  };
}

@Injectable()
export class PrismaMediaRepository extends MediaRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async create(media: NewMedia): Promise<MediaRecord> {
    const row = await this.prisma.media.create({
      data: {
        id: media.id,
        family_id: media.familyId,
        uploader_id: media.uploaderId,
        storage_key: media.storageKey,
        mime_type: media.mimeType,
        size_bytes: media.sizeBytes,
        width: media.width,
        height: media.height,
      },
    });
    return toRecord(row);
  }

  async findForActiveMember(
    mediaId: string,
    userId: string
  ): Promise<MediaRecord | null> {
    // Membership is part of the query, so a guessed id from another family
    // reads exactly like an id that does not exist.
    const row = await this.prisma.media.findFirst({
      where: {
        id: mediaId,
        family: {
          family_members: { some: { user_id: userId, status: "ACTIVE" } },
        },
      },
    });
    return row ? toRecord(row) : null;
  }
}

@Injectable()
export class PrismaOrphanMediaStore extends OrphanMediaStore {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async listCreatedBefore(
    cutoff: Date,
    afterId: string | undefined,
    limit: number
  ): Promise<Array<{ id: string; storageKey: string }>> {
    const rows = await this.prisma.media.findMany({
      where: {
        created_at: { lt: cutoff },
        ...(afterId && { id: { gt: afterId } }),
      },
      orderBy: { id: "asc" },
      take: limit,
      select: { id: true, storage_key: true },
    });
    return rows.map((row) => ({ id: row.id, storageKey: row.storage_key }));
  }

  async delete(mediaId: string): Promise<void> {
    await this.prisma.media.deleteMany({ where: { id: mediaId } });
  }

  async existingStorageKeys(storageKeys: string[]): Promise<Set<string>> {
    const rows = await this.prisma.media.findMany({
      where: { storage_key: { in: storageKeys } },
      select: { storage_key: true },
    });
    return new Set(rows.map((row) => row.storage_key));
  }
}
