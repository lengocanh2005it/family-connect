import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { NotificationPort } from "./application/notification.port.js";
import { NotificationRepository } from "./application/notification.repository.js";
import { NotificationService } from "./application/notification.service.js";
import { PrismaNotificationRepository } from "./infrastructure/prisma-notification.repository.js";

// Import this module and inject NotificationPort (docs/contracts/notification-port.md).
@Module({
  imports: [PrismaModule],
  providers: [
    { provide: NotificationRepository, useClass: PrismaNotificationRepository },
    { provide: NotificationPort, useClass: NotificationService },
  ],
  exports: [NotificationPort],
})
export class NotificationsModule {}
