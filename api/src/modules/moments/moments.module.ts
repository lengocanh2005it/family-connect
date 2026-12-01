import { Module, OnModuleInit } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { AttachmentAccessRegistry } from "../media/application/attachment-access.js";
import { MediaModule } from "../media/media.module.js";
import { CommentRepository } from "./application/comment.repository.js";
import {
  AddCommentUseCase,
  DeleteCommentUseCase,
  EditCommentUseCase,
  ListCommentsUseCase,
} from "./application/comment.use-cases.js";
import { CreateMomentUseCase } from "./application/create-moment.use-case.js";
import {
  DeleteMomentUseCase,
  EditMomentUseCase,
} from "./application/moment-author.use-cases.js";
import {
  GetMomentUseCase,
  ListFeedUseCase,
} from "./application/moment-reads.use-cases.js";
import { MomentAttachmentAccess } from "./application/moment-attachment-access.js";
import { MomentRepository } from "./application/moment.repository.js";
import { PhotoOwnership } from "./application/photo-ownership.port.js";
import { MediaModulePhotos } from "./infrastructure/media-module-photos.js";
import { PrismaCommentRepository } from "./infrastructure/prisma-comment.repository.js";
import { PrismaMomentRepository } from "./infrastructure/prisma-moment.repository.js";
import { CommentsController } from "./presentation/comments.controller.js";
import { MomentsController } from "./presentation/moments.controller.js";

/**
 * Moments composition root (F11–F14). Membership comes from FamilyModule's
 * FamilyAccessPolicy; photos come from MediaModule through ports.
 */
@Module({
  imports: [AuthModule, FamilyModule, MediaModule, PrismaModule],
  controllers: [MomentsController, CommentsController],
  providers: [
    CreateMomentUseCase,
    ListFeedUseCase,
    GetMomentUseCase,
    EditMomentUseCase,
    DeleteMomentUseCase,
    AddCommentUseCase,
    ListCommentsUseCase,
    EditCommentUseCase,
    DeleteCommentUseCase,
    MomentAttachmentAccess,
    { provide: MomentRepository, useClass: PrismaMomentRepository },
    { provide: CommentRepository, useClass: PrismaCommentRepository },
    { provide: PhotoOwnership, useClass: MediaModulePhotos },
  ],
})
export class MomentsModule implements OnModuleInit {
  constructor(
    private readonly attachmentRegistry: AttachmentAccessRegistry,
    private readonly momentAttachments: MomentAttachmentAccess
  ) {}

  // A moment's photos are readable by its family's active members (F11).
  onModuleInit(): void {
    this.attachmentRegistry.register(this.momentAttachments);
  }
}
