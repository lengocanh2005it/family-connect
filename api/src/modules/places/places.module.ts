import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { NotificationsModule } from "../notifications/notifications.module.js";
import { CheckinRepository } from "./application/checkin.repository.js";
import { CheckinsUseCases } from "./application/checkins.use-cases.js";
import { SavedPlaceRepository } from "./application/saved-place.repository.js";
import { SavedPlacesUseCases } from "./application/saved-places.use-cases.js";
import { PrismaCheckinRepository } from "./infrastructure/prisma-checkin.repository.js";
import { PrismaSavedPlaceRepository } from "./infrastructure/prisma-saved-place.repository.js";
import { CheckinsController } from "./presentation/checkins.controller.js";
import { SavedPlacesController } from "./presentation/saved-places.controller.js";

/**
 * Saved places (F08) and manual check-ins (F09). Membership comes from
 * FamilyModule's FamilyAccessPolicy and inbox rows from NotificationPort;
 * this module never reads family or notification tables itself.
 */
@Module({
  imports: [AuthModule, FamilyModule, NotificationsModule, PrismaModule],
  controllers: [SavedPlacesController, CheckinsController],
  providers: [
    SavedPlacesUseCases,
    CheckinsUseCases,
    { provide: SavedPlaceRepository, useClass: PrismaSavedPlaceRepository },
    { provide: CheckinRepository, useClass: PrismaCheckinRepository },
  ],
})
export class PlacesModule {}
