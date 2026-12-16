import { forwardRef, Module } from "@nestjs/common";
import { FamilyModule } from "../family/family.module.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyLocationsController } from "./presentation/family-locations.controller.js";
import { LocationSharesController } from "./presentation/location-shares.controller.js";
import { StartShareUseCase } from "./application/start-share.use-case.js";
import { StopShareUseCase } from "./application/stop-share.use-case.js";
import { UpdateShareUseCase } from "./application/update-share.use-case.js";
import { PublishLocationUseCase } from "./application/publish-location.use-case.js";
import { GetFamilyLocationsUseCase } from "./application/get-family-locations.use-case.js";
import { LocationShareRepository } from "./application/location-share.repository.js";
import { PrismaLocationShareRepository } from "./infrastructure/prisma-location-share.repository.js";
import { PrivacyController } from "./presentation/privacy.controller.js";
import { PrivacyRepository } from "./application/privacy.repository.js";
import { PrismaPrivacyRepository } from "./infrastructure/prisma-privacy.repository.js";
import { LocationRetentionWorker } from "./infrastructure/location-retention.worker.js";
import {
  GetPrivacyOverviewUseCase,
  RequestDataDeletionUseCase,
  StopAllSharingUseCase,
} from "./application/privacy.use-cases.js";

import { NotificationsModule } from "../notifications/notifications.module.js";
import { RealtimeModule } from "../realtime/realtime.module.js";
import { SavedPlacesService } from "./application/saved-places.service.js";
import { SavedPlacesRepository } from "./application/saved-places.repository.js";
import { PrismaSavedPlacesRepository } from "./infrastructure/prisma-saved-places.repository.js";
import { SavedPlacesController } from "./presentation/saved-places.controller.js";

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
  imports: [
    forwardRef(() => FamilyModule),
    PrismaModule,
    AuthModule,
    NotificationsModule,
    forwardRef(() => RealtimeModule),
  ],
  controllers: [
    LocationSharesController,
    FamilyLocationsController,
    PrivacyController,
    SavedPlacesController,
  ],
  providers: [
    SavedPlacesService,
    { provide: SavedPlacesRepository, useClass: PrismaSavedPlacesRepository },
    { provide: PrivacyRepository, useClass: PrismaPrivacyRepository },
    GetPrivacyOverviewUseCase,
    StopAllSharingUseCase,
    RequestDataDeletionUseCase,
    StartShareUseCase,
    StopShareUseCase,
    UpdateShareUseCase,
    PublishLocationUseCase,
    GetFamilyLocationsUseCase,
    {
      provide: LocationShareRepository,
      useClass: PrismaLocationShareRepository,
    },
    LocationRetentionWorker,
  ],
  exports: [LocationShareRepository],
})
export class LocationModule {}
