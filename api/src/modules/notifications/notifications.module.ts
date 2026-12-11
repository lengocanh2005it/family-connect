import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { InboxService } from "./application/inbox.service.js";
import { NotificationChangesRepository } from "./application/notification-changes.repository.js";
import { NotificationPort } from "./application/notification.port.js";
import { NotificationRepository } from "./application/notification.repository.js";
import { NotificationService } from "./application/notification.service.js";
import { SyncNotificationsUseCase } from "./application/sync-notifications.use-case.js";
import { PrismaNotificationChangesRepository } from "./infrastructure/prisma-notification-changes.repository.js";
import { PrismaNotificationRepository } from "./infrastructure/prisma-notification.repository.js";
import { NotificationsController } from "./presentation/notifications.controller.js";

// Import this module and inject NotificationPort (docs/contracts/notification-port.md).
@Module({
  imports: [PrismaModule, AuthModule],
  controllers: [NotificationsController],
  providers: [
    { provide: NotificationRepository, useClass: PrismaNotificationRepository },
    {
      provide: NotificationChangesRepository,
      useClass: PrismaNotificationChangesRepository,
    },
    { provide: NotificationPort, useClass: NotificationService },
    InboxService,
    SyncNotificationsUseCase,
  ],
  exports: [NotificationPort],
})
export class NotificationsModule {}
