import { Module } from "@nestjs/common";
import { FamilyLocationsController } from "./presentation/family-locations.controller.js";
import { LocationSharesController } from "./presentation/location-shares.controller.js";

/**
 * Location module – composition root.
 *
 * Currently registers only the presentation layer (controllers + DTOs) so the
 * Swagger contract is visible at /docs. Use-case providers and repository
 * bindings will be added as the application/infrastructure layers are built.
 */
@Module({
  controllers: [LocationSharesController, FamilyLocationsController],
})
export class LocationModule {}
