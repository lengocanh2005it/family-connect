import { Module } from "@nestjs/common";
import { FamilyModule } from "../family/family.module.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyLocationsController } from "./presentation/family-locations.controller.js";
import { LocationSharesController } from "./presentation/location-shares.controller.js";
import { StartShareUseCase } from "./application/start-share.use-case.js";
import { StopShareUseCase } from "./application/stop-share.use-case.js";
import { PublishLocationUseCase } from "./application/publish-location.use-case.js";
import { GetFamilyLocationsUseCase } from "./application/get-family-locations.use-case.js";
import { ListMyActiveSharesUseCase } from "./application/list-my-active-shares.use-case.js";
import { LocationShareRepository } from "./application/location-share.repository.js";
import { PrismaLocationShareRepository } from "./infrastructure/prisma-location-share.repository.js";

/**
 * Location module – composition root.
 *
 * Dependency graph (enforced by eslint-plugin-boundaries):
 *   presentation → application → domain
 *   infrastructure → application / domain
 *
 * Cross-module dependencies:
 *   • FamilyModule exports FamilyAccessPolicy (membership check)
 *   • AuthModule exports JwtAuthGuard
 *   • PrismaModule provides PrismaService
 *   • SharedModule (Global) provides Clock + IdGenerator
 */
@Module({
  imports: [FamilyModule, PrismaModule, AuthModule],
  controllers: [LocationSharesController, FamilyLocationsController],
  providers: [
    StartShareUseCase,
    StopShareUseCase,
    PublishLocationUseCase,
    GetFamilyLocationsUseCase,
    ListMyActiveSharesUseCase,
    {
      provide: LocationShareRepository,
      useClass: PrismaLocationShareRepository,
    },
  ],
})
export class LocationModule {}
