import { Module } from "@nestjs/common";
import { HealthController } from "./health.controller.js";
import { ChatModule } from "./modules/chat/chat.module.js";
import { LocationModule } from "./modules/location/location.module.js";
import { SharedModule } from "./shared/shared.module.js";

@Module({
  imports: [SharedModule, LocationModule, ChatModule],
  controllers: [HealthController],
})
export class AppModule {}
