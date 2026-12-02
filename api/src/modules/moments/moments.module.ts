import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { GetMediaStreamUseCase } from "./application/get-media-stream.use-case.js";
import { ImageSanitizerPort } from "./application/image-sanitizer.port.js";
import { MediaStoragePort } from "./application/media-storage.port.js";
import { MediaRepository } from "./application/media.repository.js";
import { UploadMediaUseCase } from "./application/upload-media.use-case.js";
import { LocalVolumeMediaStorage } from "./infrastructure/local-volume-media-storage.js";
import { PrismaMediaRepository } from "./infrastructure/prisma-media.repository.js";
import { SharpImageSanitizer } from "./infrastructure/sharp-image-sanitizer.js";
import { MediaController } from "./presentation/media.controller.js";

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
  imports: [FamilyModule, PrismaModule, AuthModule],
  controllers: [MediaController],
  providers: [
    UploadMediaUseCase,
    GetMediaStreamUseCase,
    { provide: ImageSanitizerPort, useClass: SharpImageSanitizer },
    { provide: MediaStoragePort, useClass: LocalVolumeMediaStorage },
    { provide: MediaRepository, useClass: PrismaMediaRepository },
  ],
  exports: [MediaRepository, MediaStoragePort],
})
export class MomentsModule {}
