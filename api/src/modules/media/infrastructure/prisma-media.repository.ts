import { Injectable } from "@nestjs/common";
import type { Media } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { ImageMimeType } from "../domain/image-type.js";
import {
  MediaRecord,
  MediaRepository,
  NewMedia,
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
