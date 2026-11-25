import { Module } from "@nestjs/common";
import { HealthController } from "./health.controller.js";
import { LocationModule } from "./modules/location/location.module.js";
import { SharedModule } from "./shared/shared.module.js";
import { PrismaModule } from "./infrastructure/prisma/prisma.module.js";

@Module({
  imports: [SharedModule, PrismaModule, LocationModule],
  controllers: [HealthController],
})
export class AppModule {}
