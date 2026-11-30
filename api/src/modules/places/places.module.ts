import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { SavedPlaceRepository } from "./application/saved-place.repository.js";
import { SavedPlacesUseCases } from "./application/saved-places.use-cases.js";
import { PrismaSavedPlaceRepository } from "./infrastructure/prisma-saved-place.repository.js";
import { SavedPlacesController } from "./presentation/saved-places.controller.js";

/**
 * Saved places (F08). Membership comes from FamilyModule's FamilyAccessPolicy;
 * this module never reads family tables itself.
 */
@Module({
  imports: [AuthModule, FamilyModule, PrismaModule],
  controllers: [SavedPlacesController],
  providers: [
    SavedPlacesUseCases,
    { provide: SavedPlaceRepository, useClass: PrismaSavedPlaceRepository },
  ],
})
export class PlacesModule {}
