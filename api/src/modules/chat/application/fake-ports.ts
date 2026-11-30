import type { Clock } from "../../../shared/clock.js";
import { NotFoundError } from "../../../shared/domain-error.js";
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
import type { MessageRecord, NewMessage } from "./chat.repository.js";
import type { MediaAccess } from "./media-access.port.js";

/** The fixed server time of the fake clock. */
export const NOW = new Date("2026-12-01T09:00:00.000Z");

/** The record a fake repository stores for a new message. */
export function toRecord(
  message: NewMessage,
  id: string,
  createdAt: Date
): MessageRecord {
  const { content, ...rest } = message;
  return {
    ...rest,
    id,
    type: content.type,
    body: content.type === "TEXT" ? content.body : null,
    location: content.type === "LOCATION" ? content.location : null,
    mediaId: content.type === "PHOTO" ? content.mediaId : null,
    createdAt,
  };
}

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
  const mediaChecks: {
    mediaId: string;
    uploaderId: string;
    familyId: string;
  }[] = [];
  let pending: NotifyCommand[] = [];
  let failNotify = false;
  let refuseMedia = false;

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
  // Accepts every media id unless told to refuse, as the real adapter does
  // for media the caller did not upload to this family.
  const media: MediaAccess = {
    assertAttachable(mediaId, uploaderId, familyId) {
      mediaChecks.push({ mediaId, uploaderId, familyId });
      return refuseMedia
        ? Promise.reject(new NotFoundError("Not found"))
        : Promise.resolve();
    },
  };
  const clock: Clock = { now: () => NOW };
  return {
    transactions,
    media,
    clock,
    mediaChecks,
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
    refuseMedia() {
      refuseMedia = true;
    },
  };
}
