/** Recording fakes for the ports moments calls after a write (#28, #43). */
import type {
  TransactionContext,
  TransactionRunner,
} from "../../../shared/transaction-runner.js";
import type {
  NotificationPort,
  NotifyCommand,
} from "../../notifications/application/notification.port.js";
import type { HintPublisher } from "../../realtime/application/hint-publisher.js";
import type { FamilyHint } from "../../realtime/application/hint.js";

/** Runs the work at once with a marker context; afterCommit runs at once too. */
export const TX: TransactionContext = Object.freeze({});
export const inlineTransactions: TransactionRunner = {
  run: (work) => work(TX),
  afterCommit: (_transaction, callback) => callback(),
};

export class RecordingNotifications implements NotificationPort {
  readonly notified: { command: NotifyCommand; tx?: TransactionContext }[] = [];
  readonly deleted: { entityId: string; tx?: TransactionContext }[] = [];

  async notify(command: NotifyCommand, tx?: TransactionContext) {
    this.notified.push({ command, tx });
  }

  async conversationOpened() {}

  async entityDeleted(entityId: string, tx?: TransactionContext) {
    this.deleted.push({ entityId, tx });
  }
}

export class RecordingHints implements HintPublisher {
  readonly toFamily: { familyId: string; hint: FamilyHint }[] = [];

  publishToFamily(familyId: string, hint: FamilyHint) {
    this.toFamily.push({ familyId, hint });
  }

  publishToConversation() {}

  publishToProfiles() {}
}
