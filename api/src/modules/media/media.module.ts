import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { AttachmentAccessRegistry } from "./application/attachment-access.js";
import { CleanOrphanMediaUseCase } from "./application/clean-orphan-media.use-case.js";
import { GetMediaUseCase } from "./application/get-media.use-case.js";
import { MediaAttachments } from "./application/media-attachments.js";
import {
  FileStorage,
  ImageSanitizer,
  MediaRepository,
  OrphanMediaStore,
} from "./application/media.ports.js";
import { UploadMediaUseCase } from "./application/upload-media.use-case.js";
import { LocalDiskFileStorage } from "./infrastructure/local-disk-file-storage.js";
import {
  PrismaMediaRepository,
  PrismaOrphanMediaStore,
} from "./infrastructure/prisma-media.repository.js";
import { SharpImageSanitizer } from "./infrastructure/sharp-image-sanitizer.js";
import { MediaController } from "./presentation/media.controller.js";

/**
 * Media module (W2-T2, W2-T3): private photo storage for Moments and chat.
 * Photos live on a local volume (MEDIA_STORAGE_DIR) with random names and are
 * only served by GET /v1/media/:id after a membership check.
 */
@Module({
  imports: [AuthModule, FamilyModule, PrismaModule],
  controllers: [MediaController],
  providers: [
    UploadMediaUseCase,
    GetMediaUseCase,
    MediaAttachments,
    AttachmentAccessRegistry,
    CleanOrphanMediaUseCase,
    { provide: MediaRepository, useClass: PrismaMediaRepository },
    { provide: OrphanMediaStore, useClass: PrismaOrphanMediaStore },
    { provide: FileStorage, useClass: LocalDiskFileStorage },
    { provide: ImageSanitizer, useClass: SharpImageSanitizer },
  ],
  // Chat (and later Moments) check ownership through this, never the tables.
  // AttachmentAccessRegistry: modules that attach media register who may read it.
  // CleanOrphanMediaUseCase: run by the retention scheduler (W3-N4).
  exports: [
    MediaAttachments,
    AttachmentAccessRegistry,
    CleanOrphanMediaUseCase,
  ],
})
export class MediaModule {}
