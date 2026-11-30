import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import {
  CountUnreadNotificationsUseCase,
  ListNotificationsUseCase,
  MarkAllNotificationsReadUseCase,
  MarkNotificationReadUseCase,
} from "./application/inbox.use-cases.js";
import { NotificationChangesRepository } from "./application/notification-changes.repository.js";
import { NotificationInboxRepository } from "./application/notification-inbox.repository.js";
import { NotificationPort } from "./application/notification.port.js";
import { NotificationRepository } from "./application/notification.repository.js";
import { NotificationService } from "./application/notification.service.js";
import { SyncNotificationsUseCase } from "./application/sync-notifications.use-case.js";
import { PrismaNotificationInboxRepository } from "./infrastructure/prisma-notification-inbox.repository.js";
import { PrismaNotificationRepository } from "./infrastructure/prisma-notification.repository.js";
import { NotificationsController } from "./presentation/notifications.controller.js";

// Import this module and inject NotificationPort (docs/contracts/notification-port.md).
@Module({
  imports: [AuthModule, PrismaModule],
  controllers: [NotificationsController],
  providers: [
    ListNotificationsUseCase,
    MarkNotificationReadUseCase,
    MarkAllNotificationsReadUseCase,
    CountUnreadNotificationsUseCase,
    SyncNotificationsUseCase,
    { provide: NotificationRepository, useClass: PrismaNotificationRepository },
    {
      provide: NotificationInboxRepository,
      useClass: PrismaNotificationInboxRepository,
    },
    {
      provide: NotificationChangesRepository,
      useExisting: NotificationInboxRepository,
    },
    { provide: NotificationPort, useClass: NotificationService },
  ],
  exports: [NotificationPort],
})
export class NotificationsModule {}
