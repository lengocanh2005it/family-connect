import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  TransactionRunner,
  type TransactionContext,
} from "../../../shared/transaction-runner.js";
import { HintPublisher } from "../../realtime/application/hint-publisher.js";
import {
  ENTITY_TYPE_BY_EVENT,
  EntityDeletedOptions,
  NotificationPort,
  NotifyCommand,
} from "./notification.port.js";
import { NotificationInboxRepository } from "./notification-inbox.repository.js";
import { NotificationRepository } from "./notification.repository.js";

// Dedup key per recipient: (event type, entity). The recipient is the other half of the unique index.
export const dedupKey = (
  type: NotifyCommand["type"],
  entityId: string
): string => `${type}:${entityId}`;

@Injectable()
export class NotificationService extends NotificationPort {
  constructor(
    private readonly notifications: NotificationRepository,
    private readonly inbox: NotificationInboxRepository,
    private readonly clock: Clock,
    private readonly transactions: TransactionRunner,
    private readonly hints: HintPublisher
  ) {
    super();
  }

  async notify(
    command: NotifyCommand,
    transaction?: TransactionContext
  ): Promise<void> {
    const recipientIds = command.recipientIds
      ? [...new Set(command.recipientIds)].filter(
          (id) => id !== command.actorId
        )
      : null;
    if (recipientIds?.length === 0) return;
    const occurredAt = command.occurredAt ?? this.clock.now();
    const recorded = await this.notifications.record(
      {
        familyId: command.familyId,
        actorId: command.actorId,
        eventType: command.type,
        entityType: ENTITY_TYPE_BY_EVENT[command.type],
        entityId: command.entityId,
        parentId: command.parentId ?? null,
        recipientIds,
        latestAt: occurredAt,
        dedupKey: dedupKey(command.type, command.entityId),
        collapse: command.type === "GROUP_MESSAGES",
      },
      transaction
    );
    // Ids only, and only once the rows are visible to the refetch.
    this.transactions.afterCommit(transaction, () => {
      for (const { id, recipientId } of recorded) {
        this.hints.publishToProfiles([recipientId], {
          type: "notification.created",
          notificationId: id,
          occurredAt,
        });
      }
    });
  }

  conversationOpened(
    recipientId: string,
    conversationId: string,
    transaction?: TransactionContext
  ): Promise<void> {
    return this.inbox.markConversationRead(
      recipientId,
      conversationId,
      this.clock.now(),
      transaction
    );
  }

  entityDeleted(
    entityId: string,
    transaction?: TransactionContext,
    options: EntityDeletedOptions = {}
  ): Promise<void> {
    return this.notifications.deleteForEntity(
      entityId,
      transaction,
      options.exceptRecipientId
    );
  }
}
