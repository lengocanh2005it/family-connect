import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { CreateCommentUseCase } from "./application/create-comment.use-case.js";
import { CreateMomentUseCase } from "./application/create-moment.use-case.js";
import { DeleteCommentUseCase } from "./application/delete-comment.use-case.js";
import { DeleteMomentUseCase } from "./application/delete-moment.use-case.js";
import { ListFamilyMomentsUseCase } from "./application/list-family-moments.use-case.js";
import { ListMomentCommentsUseCase } from "./application/list-moment-comments.use-case.js";
import {
  MomentNotificationPort,
  NoopMomentNotificationPort,
} from "./application/moment-notification.port.js";
import {
  MomentCommentRepository,
  MomentRepository,
} from "./application/moment.repository.js";
import { UpdateCommentUseCase } from "./application/update-comment.use-case.js";
import { UpdateMomentUseCase } from "./application/update-moment.use-case.js";
import { PrismaMomentCommentRepository } from "./infrastructure/prisma-moment-comment.repository.js";
import { PrismaMomentRepository } from "./infrastructure/prisma-moment.repository.js";
import { MomentsController } from "./presentation/moments.controller.js";

@Module({
  imports: [FamilyModule, PrismaModule, AuthModule],
  controllers: [MomentsController],
  providers: [
    CreateMomentUseCase,
    UpdateMomentUseCase,
    DeleteMomentUseCase,
    ListFamilyMomentsUseCase,
    CreateCommentUseCase,
    UpdateCommentUseCase,
    DeleteCommentUseCase,
    ListMomentCommentsUseCase,
    { provide: MomentRepository, useClass: PrismaMomentRepository },
    {
      provide: MomentCommentRepository,
      useClass: PrismaMomentCommentRepository,
    },
    {
      provide: MomentNotificationPort,
      useClass: NoopMomentNotificationPort,
    },
  ],
})
export class MomentsModule {}
