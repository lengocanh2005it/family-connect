import { Module } from "@nestjs/common";
import { HealthController } from "./health.controller.js";
import { LocationModule } from "./modules/location/location.module.js";
import { SharedModule } from "./shared/shared.module.js";

@Module({
  imports: [SharedModule, LocationModule],
  controllers: [HealthController],
})
export class AppModule {}
