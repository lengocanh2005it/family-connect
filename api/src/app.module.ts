import { Module } from "@nestjs/common";
import { HealthController } from "./health.controller.js";
import { PrismaModule } from "./infrastructure/prisma/prisma.module.js";
import { LocationModule } from "./modules/location/location.module.js";
import { RealtimeModule } from "./modules/realtime/realtime.module.js";
import { SharedModule } from "./shared/shared.module.js";

@Module({
  imports: [SharedModule, PrismaModule, LocationModule, RealtimeModule],
  controllers: [HealthController],
})
export class AppModule {}