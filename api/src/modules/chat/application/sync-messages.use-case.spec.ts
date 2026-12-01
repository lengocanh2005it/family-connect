import { NotFoundError } from "../../../shared/domain-error.js";
import type { NotificationPort } from "../../notifications/application/notification.port.js";
import { SyncCursors, SyncPosition } from "../../../shared/sync-cursor.js";
import type { ConversationAccessPolicy } from "./chat.use-cases.js";
import type {
  MessageChange,
  MessageChangesRepository,
} from "./message-changes.repository.js";
import { SyncMessagesUseCase } from "./sync-messages.use-case.js";

const CONVERSATION = "c0000000-0000-4000-8000-000000000001";
const ALICE = "a0000000-0000-4000-8000-000000000001";
const NOW = new Date("2026-12-09T10:00:00.000Z");
const at = (iso: string, id: string): MessageChange => ({
  id,
  conversationId: CONVERSATION,
  senderId: ALICE,
  clientMessageId: id,
  type: "TEXT",
  body: "hi",
  location: null,
  createdAt: new Date(iso),
  updatedAt: new Date(iso),
  deletedAt: null,
});

function setup() {
  const members = new Set([ALICE]);
  const calls: (SyncPosition | null)[] = [];
  const listedIds: string[] = [];
  const rows = [
    at("2026-12-09T09:00:00.000Z", "10000000-0000-4000-8000-000000000001"),
    at("2026-12-09T09:00:00.000Z", "10000000-0000-4000-8000-000000000002"),
  ];
  const repository: MessageChangesRepository = {
    async listMessageChanges(conversationId, after, limit) {
      listedIds.push(conversationId);
      calls.push(after);
      return rows.slice(0, limit);
    },
  };
  const access = {
    async requireMember(callerId: string, conversationId: string) {
      if (!members.has(callerId)) throw new NotFoundError("Not found");
      // Like PostgreSQL's uuid type: the stored id is lower case.
      return { id: conversationId.toLowerCase(), type: "GROUP" };
    },
  } as unknown as ConversationAccessPolicy;
  const cursors = new SyncCursors("secret", { now: async () => NOW });
  const opened: { recipientId: string; conversationId: string }[] = [];
  const notifications = {
    async conversationOpened(recipientId: string, conversationId: string) {
      opened.push({ recipientId, conversationId });
    },
  } as unknown as NotificationPort;
  return {
    members,
    calls,
    listedIds,
    opened,
    sync: new SyncMessagesUseCase(repository, access, cursors, notifications),
  };
}

it("pages through clock-equal messages by id", async () => {
  const { sync, calls } = setup();

  const first = await sync.execute(ALICE, CONVERSATION, { limit: 1 });
  await sync.execute(ALICE, CONVERSATION, { since: first.nextCursor });

  expect(first.hasMore).toBe(true);
  expect(calls).toEqual([
    null,
    {
      updatedAt: new Date("2026-12-09T09:00:00.000Z"),
      id: "10000000-0000-4000-8000-000000000001",
    },
  ]);
});

it("hides the conversation from a non-member before reading the cursor", async () => {
  const { sync, members, calls, opened } = setup();
  members.clear();

  await expect(
    sync.execute(ALICE, CONVERSATION, { since: "not-a-cursor" })
  ).rejects.toBeInstanceOf(NotFoundError);
  expect(calls).toEqual([]);
  expect(opened).toEqual([]);
});

it("marks the conversation read for the caller, since an open chat catches up here", async () => {
  const { sync, opened } = setup();

  await sync.execute(ALICE, CONVERSATION, {});

  expect(opened).toEqual([
    { recipientId: ALICE, conversationId: CONVERSATION },
  ]);
});

it("uses the stored conversation id for the stream, the query and the read mark", async () => {
  const { sync, listedIds, opened } = setup();

  const first = await sync.execute(ALICE, CONVERSATION.toUpperCase(), {
    limit: 1,
  });
  // A cursor from the upper-case URL still works on the lower-case one.
  await sync.execute(ALICE, CONVERSATION, { since: first.nextCursor });

  expect(listedIds).toEqual([CONVERSATION, CONVERSATION]);
  expect(opened.map((o) => o.conversationId)).toEqual([
    CONVERSATION,
    CONVERSATION,
  ]);
});
