import { Injectable } from "@nestjs/common";
import { FamilyMemberStatus } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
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
  constructor(private readonly prisma: PrismaService) {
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
}
