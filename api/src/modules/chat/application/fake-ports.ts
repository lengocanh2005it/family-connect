import type {
  TransactionContext,
  TransactionRunner,
} from "../../../shared/transaction-runner.js";
import type {
  NotificationPort,
  NotifyCommand,
} from "../../notifications/application/notification.port.js";
import type {
  ConversationRooms,
  HintPublisher,
} from "../../realtime/application/hint-publisher.js";
import type { ConversationHint } from "../../realtime/application/hint.js";

/**
 * In-memory stand-ins for the ports chat calls, for unit tests. Effects are
 * recorded once the fake transaction commits, so a test can see a rollback.
 */
export function fakeChatPorts() {
  const notified: NotifyCommand[] = [];
  const opened: { recipientId: string; conversationId: string }[] = [];
  const published: { conversationId: string; hint: ConversationHint }[] = [];
  const joined: {
    conversationId: string;
    familyId: string;
    profileIds?: readonly string[];
  }[] = [];
  let pending: NotifyCommand[] = [];
  let failNotify = false;

  const transactions: TransactionRunner = {
    async run(work) {
      pending = [];
      const result = await work({} as TransactionContext);
      notified.push(...pending);
      return result;
    },
    afterCommit: (_transaction, callback) => callback(),
  };
  const notifications: NotificationPort = {
    notify(command) {
      if (failNotify) return Promise.reject(new Error("notify failed"));
      pending.push(command);
      return Promise.resolve();
    },
    conversationOpened(recipientId, conversationId) {
      opened.push({ recipientId, conversationId });
      return Promise.resolve();
    },
    entityDeleted: () => Promise.resolve(),
  };
  const hints: HintPublisher = {
    publishToConversation(conversationId, hint) {
      published.push({ conversationId, hint });
    },
    publishToFamily: () => undefined,
    publishToProfiles: () => undefined,
  };
  const rooms: ConversationRooms = {
    joinConversation(conversationId, familyId, profileIds) {
      joined.push({ conversationId, familyId, profileIds });
    },
  };
  return {
    transactions,
    notifications,
    hints,
    rooms,
    notified,
    opened,
    published,
    joined,
    failNotifications() {
      failNotify = true;
    },
  };
}
