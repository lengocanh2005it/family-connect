import { Module } from "@nestjs/common";
import { HealthController } from "./health.controller.js";
import { PublicLinksController } from "./public-links.controller.js";
import { PrismaModule } from "./infrastructure/prisma/prisma.module.js";
import { AuthModule } from "./modules/auth/auth.module.js";
import { ChatModule } from "./modules/chat/chat.module.js";
import { CleanupModule } from "./modules/family/cleanup.module.js";
import { FamilyModule } from "./modules/family/family.module.js";
import { LocationModule } from "./modules/location/location.module.js";
import { MomentsModule } from "./modules/moments/moments.module.js";
import { NotificationsModule } from "./modules/notifications/notifications.module.js";
import { RealtimeModule } from "./modules/realtime/realtime.module.js";
import { SharedModule } from "./shared/shared.module.js";

@Module({
  imports: [
    SharedModule,
    PrismaModule,
    AuthModule,
    FamilyModule,
    LocationModule,
    MomentsModule,
    ChatModule,
    NotificationsModule,
    RealtimeModule,
    CleanupModule,
  ],
  controllers: [HealthController, PublicLinksController],
})
export class AppModule {}
