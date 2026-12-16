import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  ENTITY_TYPE_BY_EVENT,
  NotificationPort,
  NotifiedRecipient,
  NotifyCommand,
} from "./notification.port.js";
import { NotificationRepository } from "./notification.repository.js";

// Dedup key per recipient: (event type, entity). The recipient is the other half of the unique index.
export const dedupKey = (
  type: NotifyCommand["type"],
  entityId: string,
  suffix?: string
): string => `${type}:${entityId}${suffix ? `:${suffix}` : ""}`;

@Injectable()
export class NotificationService extends NotificationPort {
  constructor(
    private readonly notifications: NotificationRepository,
    private readonly clock: Clock
  ) {
    super();
  }

  async notify(
    command: NotifyCommand,
    transaction?: TransactionContext
  ): Promise<NotifiedRecipient[]> {
    const recipientIds = command.recipientIds
      ? [...new Set(command.recipientIds)].filter(
          (id) => id !== command.actorId
        )
      : null;
    if (recipientIds?.length === 0) return [];
    return this.notifications.record(
      {
        familyId: command.familyId,
        actorId: command.actorId,
        eventType: command.type,
        entityType: ENTITY_TYPE_BY_EVENT[command.type],
        entityId: command.entityId,
        parentId: command.parentId ?? null,
        recipientIds,
        latestAt: command.occurredAt ?? this.clock.now(),
        dedupKey: dedupKey(
          command.type,
          command.entityId,
          command.dedupKeySuffix
        ),
        collapse: command.type === "GROUP_MESSAGES",
      },
      transaction
    );
  }

  conversationRead(
    recipientId: string,
    conversationId: string,
    transaction?: TransactionContext
  ): Promise<void> {
    return this.notifications.markConversationRead(
      recipientId,
      conversationId,
      this.clock.now(),
      transaction
    );
  }

  entityDeleted(
    entityId: string,
    transaction?: TransactionContext
  ): Promise<void> {
    return this.notifications.deleteForEntity(entityId, transaction);
  }
}
