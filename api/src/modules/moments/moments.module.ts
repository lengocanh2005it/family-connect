import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { NotificationsModule } from "../notifications/notifications.module.js";
import { RealtimeModule } from "../realtime/realtime.module.js";
import { AvatarRepository } from "./application/avatar.repository.js";
import {
  GetAvatarUseCase,
  RemoveAvatarUseCase,
  SetAvatarUseCase,
} from "./application/avatar.use-cases.js";
import { CreateCommentUseCase } from "./application/create-comment.use-case.js";
import { AttachmentAccessRegistry } from "./application/attachment-access.js";
import { CreateMomentUseCase } from "./application/create-moment.use-case.js";
import { DeleteCommentUseCase } from "./application/delete-comment.use-case.js";
import { DeleteMomentUseCase } from "./application/delete-moment.use-case.js";
import { GetMediaStreamUseCase } from "./application/get-media-stream.use-case.js";
import { ImageSanitizerPort } from "./application/image-sanitizer.port.js";
import { MomentChangesRepository } from "./application/moment-changes.repository.js";
import { MomentReactionRepository } from "./application/moment-reaction.repository.js";
import { RemoveReactionUseCase } from "./application/remove-reaction.use-case.js";
import { SetReactionUseCase } from "./application/set-reaction.use-case.js";
import { SyncMomentsUseCase } from "./application/sync-moments.use-case.js";
import { ListFamilyMomentsUseCase } from "./application/list-family-moments.use-case.js";
import { ListMomentCommentsUseCase } from "./application/list-moment-comments.use-case.js";
import { MediaStoragePort } from "./application/media-storage.port.js";
import { MediaRepository } from "./application/media.repository.js";
import {
  MomentCommentRepository,
  MomentRepository,
} from "./application/moment.repository.js";
import { UpdateCommentUseCase } from "./application/update-comment.use-case.js";
import { UpdateMomentUseCase } from "./application/update-moment.use-case.js";
import { UploadMediaUseCase } from "./application/upload-media.use-case.js";
import { PrismaAvatarRepository } from "./infrastructure/prisma-avatar.repository.js";
import {
  AzureBlobMediaStorage,
  createAzureBlobContainerClient,
} from "./infrastructure/azure-blob-media-storage.js";
import { LocalVolumeMediaStorage } from "./infrastructure/local-volume-media-storage.js";
import { PrismaMediaRepository } from "./infrastructure/prisma-media.repository.js";
import { PrismaMomentCommentRepository } from "./infrastructure/prisma-moment-comment.repository.js";
import { PrismaMomentChangesRepository } from "./infrastructure/prisma-moment-changes.repository.js";
import { PrismaMomentReactionRepository } from "./infrastructure/prisma-moment-reaction.repository.js";
import { PrismaMomentRepository } from "./infrastructure/prisma-moment.repository.js";
import { OrphanMediaCleanupWorker } from "./infrastructure/orphan-media-cleanup.worker.js";
import { SharpImageSanitizer } from "./infrastructure/sharp-image-sanitizer.js";
import { AvatarController } from "./presentation/avatar.controller.js";
import { MediaController } from "./presentation/media.controller.js";
import { MomentChangesController } from "./presentation/moment-changes.controller.js";
import { MomentsController } from "./presentation/moments.controller.js";
import { ReactionsController } from "./presentation/reactions.controller.js";

/**
 * Moments & Media module – composition root.
 *
 * Cross-module dependencies:
 *   • FamilyModule exports FamilyAccessPolicy (active membership check)
 *   • AuthModule exports JwtAuthGuard
 *   • PrismaModule provides PrismaService
 *   • SharedModule (Global) provides IdGenerator
 */
@Module({
  imports: [
    FamilyModule,
    PrismaModule,
    AuthModule,
    NotificationsModule,
    RealtimeModule,
  ],
  controllers: [
    MomentsController,
    MomentChangesController,
    ReactionsController,
    MediaController,
    AvatarController,
  ],
  providers: [
    CreateMomentUseCase,
    UpdateMomentUseCase,
    DeleteMomentUseCase,
    ListFamilyMomentsUseCase,
    SyncMomentsUseCase,
    CreateCommentUseCase,
    UpdateCommentUseCase,
    DeleteCommentUseCase,
    ListMomentCommentsUseCase,
    SetReactionUseCase,
    RemoveReactionUseCase,
    UploadMediaUseCase,
    GetMediaStreamUseCase,
    SetAvatarUseCase,
    RemoveAvatarUseCase,
    GetAvatarUseCase,
    AttachmentAccessRegistry,
    { provide: MomentRepository, useClass: PrismaMomentRepository },
    {
      provide: MomentChangesRepository,
      useClass: PrismaMomentChangesRepository,
    },
    {
      provide: MomentCommentRepository,
      useClass: PrismaMomentCommentRepository,
    },
    {
      provide: MomentReactionRepository,
      useClass: PrismaMomentReactionRepository,
    },
    { provide: ImageSanitizerPort, useClass: SharpImageSanitizer },
    {
      provide: MediaStoragePort,
      useFactory: () =>
        process.env.MEDIA_STORAGE_BACKEND === "azure"
          ? new AzureBlobMediaStorage(createAzureBlobContainerClient())
          : new LocalVolumeMediaStorage(),
    },
    { provide: MediaRepository, useClass: PrismaMediaRepository },
    { provide: AvatarRepository, useClass: PrismaAvatarRepository },
    OrphanMediaCleanupWorker,
  ],
  exports: [MediaRepository, MediaStoragePort, AttachmentAccessRegistry],
})
export class MomentsModule {}
