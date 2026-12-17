import { jest } from "@jest/globals";
import {
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  FamilyRepository,
  FamilySummary,
} from "../../family/application/family.repository.js";
import type { NotificationPort } from "../../notifications/application/notification.port.js";
import type { HintPublisher } from "../../realtime/application/hint-publisher.js";
import {
  ChatRepository,
  ConversationRecord,
  MessagePosition,
  MessageRecord,
  NewMessage,
  StoredMessage,
} from "./chat.repository.js";
import {
  ClientMessageIdReusedError,
  ConversationAccessPolicy,
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  MarkConversationReadUseCase,
  SendMessageUseCase,
} from "./chat.use-cases.js";
import { MediaAccess } from "./media-access.port.js";

class FakeMediaAccess extends MediaAccess {
  readonly owned = new Set<string>();

  isOwnedBy(mediaId: string, uploaderId: string, familyId: string) {
    return Promise.resolve(
      this.owned.has(`${familyId}:${uploaderId}:${mediaId.toLowerCase()}`)
    );
  }
}

class FakeFamilies extends FamilyRepository {
  readonly active = new Set<string>();

  findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null> {
    return Promise.resolve(
      this.active.has(`${familyId}:${profileId}`)
        ? { id: familyId, name: "Family" }
        : null
    );
  }

  lockFamily(_tx: never, familyId: string): Promise<boolean> {
    return Promise.resolve(
      [...this.active].some((key) => key.startsWith(`${familyId}:`))
    );
  }

  findActiveMembershipRole(
    _tx: never,
    familyId: string,
    profileId: string
  ): Promise<"MEMBER" | null> {
    return Promise.resolve(
      this.active.has(`${familyId}:${profileId}`) ? "MEMBER" : null
    );
  }

  lockProfile(_tx: never, _profileId: string): Promise<void> {
    return Promise.resolve();
  }
}

class FakeChat extends ChatRepository {
  readonly conversations: ConversationRecord[] = [];
  /** `conversationId:userId` of DIRECT conversation members who have not left. */
  readonly conversationMembers = new Set<string>();
  /** Ids of DIRECT conversations with a member who has left. */
  readonly departed = new Set<string>();
  readonly messages: MessageRecord[] = [];
  private tick = 0;

  findOrCreateGroup(
    familyId: string,
    _profileId: string
  ): Promise<ConversationRecord> {
    let group = this.conversations.find(
      (c) => c.familyId === familyId && c.type === "GROUP"
    );
    if (!group) {
      group = {
        id: `conv-${this.conversations.length + 1}`,
        familyId,
        type: "GROUP",
        createdAt: new Date(0),
      };
      this.conversations.push(group);
    }
    return Promise.resolve(group);
  }

  findOrCreateDirect(
    familyId: string,
    userA: string,
    userB: string
  ): Promise<ConversationRecord> {
    const existing = this.conversations.find(
      (c) => c.familyId === familyId && c.type === "DIRECT"
    );
    if (existing) return Promise.resolve(existing);
    const created: ConversationRecord = {
      id: `direct-${this.conversations.length + 1}`,
      familyId,
      type: "DIRECT",
      createdAt: new Date(0),
    };
    void userA;
    void userB;
    this.conversations.push(created);
    return Promise.resolve(created);
  }

  markLeftForFamily(
    _tx: never,
    _familyId: string,
    _userId: string,
    _leftAt: Date
  ): Promise<void> {
    return Promise.resolve();
  }

  restoreGroupMembership(_tx: never, _familyId: string, _profileId: string) {
    return Promise.resolve();
  }

  isActiveConversationMember(conversationId: string, userId: string) {
    return Promise.resolve(
      this.conversationMembers.has(`${conversationId}:${userId}`)
    );
  }

  hasDepartedMember(conversationId: string) {
    return Promise.resolve(this.departed.has(conversationId));
  }

  findConversation(id: string): Promise<ConversationRecord | null> {
    // Like PostgreSQL's uuid type: lookup ignores case, the row is canonical.
    return Promise.resolve(
      this.conversations.find((c) => c.id === id.toLowerCase()) ?? null
    );
  }

  activeMemberIds(conversationId: string): Promise<string[]> {
    return Promise.resolve(
      [...this.conversationMembers]
        .filter((key) => key.startsWith(`${conversationId}:`))
        .map((key) => key.slice(conversationId.length + 1))
    );
  }

  listConversationsWithMedia(mediaId: string): Promise<ConversationRecord[]> {
    return Promise.resolve(
      this.conversations.filter((c) =>
        this.messages.some(
          (m) => m.conversationId === c.id && m.mediaId === mediaId
        )
      )
    );
  }

  insertMessageOnce(message: NewMessage): Promise<StoredMessage> {
    let stored = this.messages.find(
      (m) =>
        m.senderId === message.senderId &&
        m.clientMessageId === message.clientMessageId
    );
    const created = !stored;
    if (!stored) {
      this.tick += 1;
      const { content, ...fields } = message;
      const row: MessageRecord = {
        ...fields,
        id: `00000000-0000-4000-8000-${String(this.tick).padStart(12, "0")}`,
        type: content.type,
        body:
          content.type === "LOCATION" || content.type === "PHOTO"
            ? null
            : content.body,
        // Like the uuid column: stored and returned in lowercase.
        mediaId:
          content.type === "PHOTO" ? content.mediaId.toLowerCase() : null,
        // A copy, like a database row: later edits to the input change nothing.
        location:
          (content.type === "LOCATION" || content.type === "HELP") &&
          content.location
            ? { ...content.location }
            : null,
        // Two messages share each timestamp so the id tie-break is exercised.
        createdAt: new Date(Math.ceil(this.tick / 2) * 1000),
      };
      stored = row;
      this.messages.push(row);
    }
    return Promise.resolve({ message: stored, created });
  }

  listMessages(
    conversationId: string,
    before: MessagePosition | null,
    limit: number
  ): Promise<MessageRecord[]> {
    const key = (m: { createdAt: Date; id: string }) =>
      `${m.createdAt.toISOString()}|${m.id}`;
    return Promise.resolve(
      this.messages
        .filter((m) => m.conversationId === conversationId)
        .filter((m) => !before || key(m) < key(before))
        .sort((a, b) => key(b).localeCompare(key(a)))
        .slice(0, limit)
    );
  }
}

const FAMILY = "family-1";
const ALICE = "alice";
const OUTSIDER = "mallory";

/** The server clock in these tests. */
const NOW = new Date("2026-12-01T09:00:00.000Z");

/** The ports a send announces through; `notify` reports no inbox rows. */
function fakeAnnouncers() {
  const notifications = {
    notify: jest.fn<NotificationPort["notify"]>(),
    conversationRead: jest.fn<NotificationPort["conversationRead"]>(),
    entityDeleted: jest.fn<NotificationPort["entityDeleted"]>(),
  };
  notifications.notify.mockResolvedValue([]);
  const hints = {
    publishToFamily: jest.fn<HintPublisher["publishToFamily"]>(),
    publishToConversation: jest.fn<HintPublisher["publishToConversation"]>(),
    publishToProfiles: jest.fn<HintPublisher["publishToProfiles"]>(),
  };
  return { notifications, hints };
}

function sendUseCase(
  chat: ChatRepository,
  access: ConversationAccessPolicy,
  { notifications, hints } = fakeAnnouncers(),
  media = new FakeMediaAccess()
) {
  return new SendMessageUseCase(
    chat,
    access,
    { now: () => NOW },
    notifications,
    hints,
    media
  );
}

function setup() {
  const families = new FakeFamilies();
  families.active.add(`${FAMILY}:${ALICE}`);
  const chat = new FakeChat();
  const policy = new FamilyAccessPolicy(families);
  const access = new ConversationAccessPolicy(chat, policy);
  const { notifications, hints } = fakeAnnouncers();
  const media = new FakeMediaAccess();
  return {
    families,
    chat,
    notifications,
    hints,
    media,
    getGroup: new GetGroupConversationUseCase(chat, policy),
    send: sendUseCase(chat, access, { notifications, hints }, media),
    list: new ListMessagesUseCase(chat, access),
    markRead: new MarkConversationReadUseCase(access, notifications),
  };
}

describe("GetGroupConversationUseCase", () => {
  it("creates the group on first access and returns the same one after", async () => {
    const { getGroup, chat } = setup();

    const first = await getGroup.execute(ALICE, FAMILY);
    const second = await getGroup.execute(ALICE, FAMILY);

    expect(second).toEqual(first);
    expect(chat.conversations).toHaveLength(1);
  });

  it("hides the family from an outsider and creates nothing", async () => {
    const { getGroup, chat } = setup();

    await expect(getGroup.execute(OUTSIDER, FAMILY)).rejects.toBeInstanceOf(
      NotFoundError
    );
    expect(chat.conversations).toHaveLength(0);
  });
});

describe("SendMessageUseCase", () => {
  const send = (
    useCase: SendMessageUseCase,
    conversationId: string,
    overrides: Partial<{ callerId: string; body: string; id: string }> = {}
  ) =>
    useCase.execute({
      callerId: overrides.callerId ?? ALICE,
      conversationId,
      clientMessageId: overrides.id ?? "cmid-1",
      content: { type: "TEXT", body: overrides.body ?? "hi" },
    });

  it("stores the message with the caller as sender", async () => {
    const { getGroup, send: useCase } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    const message = await send(useCase, group.id);

    expect(message).toMatchObject({
      conversationId: group.id,
      senderId: ALICE,
      body: "hi",
    });
  });

  it("returns the stored message on a retry with the same clientMessageId (T13)", async () => {
    const { getGroup, send: useCase, chat } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    const first = await send(useCase, group.id);
    const retry = await send(useCase, group.id);

    expect(retry).toEqual(first);
    expect(chat.messages).toHaveLength(1);
  });

  it("accepts an upper-case conversation id and its retries (T13)", async () => {
    const { getGroup, send: useCase, chat } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    const first = await send(useCase, group.id.toUpperCase());
    const retry = await send(useCase, group.id);

    expect(first.conversationId).toBe(group.id);
    expect(retry).toEqual(first);
    expect(chat.messages).toHaveLength(1);
  });

  it("rejects a reused clientMessageId with a different body", async () => {
    const { getGroup, send: useCase } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);
    await send(useCase, group.id);

    await expect(
      send(useCase, group.id, { body: "changed" })
    ).rejects.toBeInstanceOf(ClientMessageIdReusedError);
  });

  it("rejects a reused clientMessageId in another conversation", async () => {
    const { getGroup, send: useCase, families } = setup();
    families.active.add(`family-2:${ALICE}`);
    const group = await getGroup.execute(ALICE, FAMILY);
    const other = await getGroup.execute(ALICE, "family-2");
    await send(useCase, group.id);

    await expect(send(useCase, other.id)).rejects.toBeInstanceOf(
      ClientMessageIdReusedError
    );
  });

  it.each([
    ["an unknown conversation", "missing", ALICE],
    ["an outsider", "conv-1", OUTSIDER],
  ])(
    "returns not found for %s and stores nothing",
    async (_case, id, caller) => {
      const { getGroup, send: useCase, chat } = setup();
      await getGroup.execute(ALICE, FAMILY);

      await expect(
        send(useCase, id, { callerId: caller })
      ).rejects.toBeInstanceOf(NotFoundError);
      expect(chat.messages).toHaveLength(0);
    }
  );

  it("returns not found once the member becomes inactive", async () => {
    const { getGroup, send: useCase, families } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);
    families.active.delete(`${FAMILY}:${ALICE}`);

    await expect(send(useCase, group.id)).rejects.toBeInstanceOf(NotFoundError);
  });
});

describe("ListMessagesUseCase", () => {
  async function withMessages(count: number) {
    const ctx = setup();
    const group = await ctx.getGroup.execute(ALICE, FAMILY);
    for (let i = 1; i <= count; i += 1) {
      await ctx.send.execute({
        callerId: ALICE,
        conversationId: group.id,
        clientMessageId: `cmid-${i}`,
        content: { type: "TEXT", body: `m${i}` },
      });
    }
    return { ...ctx, group };
  }

  it("pages newest first and follows the cursor without gaps or repeats", async () => {
    const { list, group } = await withMessages(5);

    const first = await list.execute(ALICE, group.id, { limit: 2 });
    const second = await list.execute(ALICE, group.id, {
      limit: 2,
      cursor: first.nextCursor!,
    });
    const last = await list.execute(ALICE, group.id, {
      limit: 2,
      cursor: second.nextCursor!,
    });

    expect(
      [...first.items, ...second.items, ...last.items].map((m) => m.body)
    ).toEqual(["m5", "m4", "m3", "m2", "m1"]);
    expect(last.nextCursor).toBeNull();
  });

  it("lists the same history for an upper-case conversation id", async () => {
    const { list, group } = await withMessages(2);

    const page = await list.execute(ALICE, group.id.toUpperCase(), {});

    expect(page.items.map((m) => m.body)).toEqual(["m2", "m1"]);
  });

  it("returns a null cursor when one page holds everything", async () => {
    const { list, group } = await withMessages(2);

    const page = await list.execute(ALICE, group.id, {});

    expect(page.items).toHaveLength(2);
    expect(page.nextCursor).toBeNull();
  });

  it.each(["garbage", Buffer.from('{"t":"x","id":1}').toString("base64url")])(
    "rejects a malformed cursor %#",
    async (cursor) => {
      const { list, group } = await withMessages(1);

      await expect(
        list.execute(ALICE, group.id, { cursor })
      ).rejects.toBeInstanceOf(ValidationError);
    }
  );

  it("hides the history from an outsider", async () => {
    const { list, group } = await withMessages(1);

    await expect(list.execute(OUTSIDER, group.id, {})).rejects.toBeInstanceOf(
      NotFoundError
    );
  });
});

describe("ConversationAccessPolicy on a DIRECT conversation", () => {
  const BOB = "bob";
  const CAROL = "carol";

  function withDm() {
    const ctx = setup();
    for (const user of [BOB, CAROL])
      ctx.families.active.add(`${FAMILY}:${user}`);
    const dm: ConversationRecord = {
      id: "dm-1",
      familyId: FAMILY,
      type: "DIRECT",
      createdAt: new Date(0),
    };
    ctx.chat.conversations.push(dm);
    ctx.chat.conversationMembers.add(`${dm.id}:${ALICE}`);
    ctx.chat.conversationMembers.add(`${dm.id}:${BOB}`);
    return {
      ...ctx,
      dm,
      access: new ConversationAccessPolicy(
        ctx.chat,
        new FamilyAccessPolicy(ctx.families)
      ),
    };
  }

  it("admits an active conversation member", async () => {
    const { access, dm } = withDm();

    await expect(access.requireMember(BOB, dm.id)).resolves.toEqual(dm);
  });

  it("admits a conversation member by an upper-case conversation id", async () => {
    const { access, dm } = withDm();

    await expect(
      access.requireMember(BOB, dm.id.toUpperCase())
    ).resolves.toEqual(dm);
  });

  it("hides the DM from an active member of the family who is not in it", async () => {
    const { access, dm } = withDm();

    await expect(access.requireMember(CAROL, dm.id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("hides the DM from a conversation member whose membership became inactive", async () => {
    const { access, dm, families } = withDm();
    families.active.delete(`${FAMILY}:${BOB}`);

    await expect(access.requireMember(BOB, dm.id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("closes an archived DM to new messages but keeps its history readable", async () => {
    const { access, dm, chat } = withDm();
    const send = sendUseCase(chat, access);
    const list = new ListMessagesUseCase(chat, access);
    const message = (id: string) => ({
      callerId: ALICE,
      conversationId: dm.id,
      clientMessageId: id,
      content: { type: "TEXT" as const, body: "hi" },
    });
    await send.execute(message("cmid-1"));
    // Bob left the family; his participation is marked left (#30).
    chat.conversationMembers.delete(`${dm.id}:${BOB}`);
    chat.departed.add(dm.id);

    await expect(send.execute(message("cmid-2"))).rejects.toBeInstanceOf(
      NotFoundError
    );
    expect(chat.messages).toHaveLength(1);
    const page = await list.execute(ALICE, dm.id, {});
    expect(page.items).toHaveLength(1);
  });

  it("answers not-found for a snapshot sent to an archived DM, whatever its capture time", async () => {
    const { access, dm, chat } = withDm();
    const send = sendUseCase(chat, access);
    chat.departed.add(dm.id);
    const location = (capturedAt: Date) =>
      send.execute({
        callerId: ALICE,
        conversationId: dm.id,
        clientMessageId: "cmid-loc",
        content: {
          type: "LOCATION",
          location: { lat: 10.76, lon: 106.66, accuracy: 12.5, capturedAt },
        },
      });

    await expect(location(NOW)).rejects.toBeInstanceOf(NotFoundError);
    // The closed conversation is reported before the capture-time rule.
    const future = new Date(NOW.getTime() + 10 * 60 * 1000);
    await expect(location(future)).rejects.toBeInstanceOf(NotFoundError);
    expect(chat.messages).toHaveLength(0);
  });
});

describe("SendMessageUseCase with a LOCATION snapshot (F18, T09)", () => {
  const snapshot = {
    lat: 10.762622,
    lon: 106.660172,
    accuracy: 12.5,
    capturedAt: new Date("2026-12-01T08:59:00.000Z"),
  };

  async function sendLocation(
    location: typeof snapshot,
    clientMessageId = "cmid-loc"
  ) {
    const ctx = setup();
    const group = await ctx.getGroup.execute(ALICE, FAMILY);
    const sendIt = (where: typeof snapshot, id = clientMessageId) =>
      ctx.send.execute({
        callerId: ALICE,
        conversationId: group.id,
        clientMessageId: id,
        content: { type: "LOCATION", location: where },
      });
    return { ...ctx, group, sendIt, first: await sendIt(location) };
  }

  it("stores the snapshot as sent, with no text", async () => {
    const { first } = await sendLocation(snapshot);

    expect(first).toMatchObject({
      type: "LOCATION",
      body: null,
      location: snapshot,
    });
  });

  it("returns the stored message on a retry with the same snapshot", async () => {
    const { first, sendIt, chat } = await sendLocation(snapshot);

    await expect(sendIt({ ...snapshot })).resolves.toEqual(first);
    expect(chat.messages).toHaveLength(1);
  });

  it("never changes a stored snapshot: a resend with other values is rejected", async () => {
    const { sendIt, chat } = await sendLocation(snapshot);

    await expect(
      sendIt({ ...snapshot, lat: snapshot.lat + 0.01 })
    ).rejects.toBeInstanceOf(ClientMessageIdReusedError);
    expect(chat.messages[0]?.location).toEqual(snapshot);
  });

  it("rejects a text message that reuses the snapshot's clientMessageId", async () => {
    const { send, group } = await sendLocation(snapshot);

    await expect(
      send.execute({
        callerId: ALICE,
        conversationId: group.id,
        clientMessageId: "cmid-loc",
        content: { type: "TEXT", body: "hi" },
      })
    ).rejects.toBeInstanceOf(ClientMessageIdReusedError);
  });

  it("accepts an old capture time, and up to 5 minutes ahead for a fast phone clock", async () => {
    const old = { ...snapshot, capturedAt: new Date("2026-11-01T00:00:00Z") };
    const ahead = {
      ...snapshot,
      capturedAt: new Date(NOW.getTime() + 5 * 60 * 1000),
    };

    await expect(sendLocation(old)).resolves.toBeDefined();
    await expect(sendLocation(ahead)).resolves.toBeDefined();
  });

  it("rejects a capture time more than 5 minutes in the future", async () => {
    const future = {
      ...snapshot,
      capturedAt: new Date(NOW.getTime() + 5 * 60 * 1000 + 1),
    };

    await expect(sendLocation(future)).rejects.toBeInstanceOf(ValidationError);
  });
});

describe("SendMessageUseCase announces a new message (F19, #28)", () => {
  const BOB = "bob";
  const text = (clientMessageId: string) => ({
    callerId: ALICE,
    clientMessageId,
    content: { type: "TEXT" as const, body: "hi" },
  });

  async function groupSetup() {
    const s = setup();
    const group = await s.getGroup.execute(ALICE, FAMILY);
    return { ...s, group };
  }

  async function directSetup() {
    const s = setup();
    s.families.active.add(`${FAMILY}:${BOB}`);
    const dm = await s.chat.findOrCreateDirect(FAMILY, ALICE, BOB);
    s.chat.conversationMembers.add(`${dm.id}:${ALICE}`);
    s.chat.conversationMembers.add(`${dm.id}:${BOB}`);
    return { ...s, dm };
  }

  it("collapses a group message into the family's GROUP_MESSAGES row and hints the conversation", async () => {
    const { send, group, notifications, hints } = await groupSetup();
    const message = await send.execute({
      ...text("c-1"),
      conversationId: group.id,
    });

    // No recipientIds: the port notifies every active member but the actor.
    expect(notifications.notify.mock.calls).toEqual([
      [
        {
          type: "GROUP_MESSAGES",
          familyId: FAMILY,
          actorId: ALICE,
          entityId: group.id,
          occurredAt: message.createdAt,
        },
      ],
    ]);
    expect(hints.publishToConversation.mock.calls).toEqual([
      [
        {
          type: "message.created",
          familyId: FAMILY,
          conversationId: group.id,
          messageId: message.id,
          occurredAt: message.createdAt,
        },
      ],
    ]);
  });

  it("notifies only the other member of a DM, about the message", async () => {
    const { send, dm, notifications } = await directSetup();
    const message = await send.execute({
      callerId: ALICE,
      conversationId: dm.id,
      clientMessageId: "c-1",
      content: {
        type: "LOCATION",
        location: { lat: 10.5, lon: 106.5, accuracy: 5, capturedAt: NOW },
      },
    });

    expect(notifications.notify.mock.calls).toEqual([
      [
        {
          type: "DM_RECEIVED",
          familyId: FAMILY,
          actorId: ALICE,
          entityId: message.id,
          parentId: dm.id,
          recipientIds: [BOB],
          occurredAt: message.createdAt,
        },
      ],
    ]);
  });

  it("hints each recipient whose inbox row was created or collapsed", async () => {
    const { send, group, notifications, hints } = await groupSetup();
    notifications.notify.mockResolvedValue([
      { recipientId: BOB, notificationId: "n-1" },
    ]);
    const message = await send.execute({
      ...text("c-1"),
      conversationId: group.id,
    });

    expect(hints.publishToProfiles.mock.calls).toEqual([
      [
        [BOB],
        {
          type: "notification.created",
          notificationId: "n-1",
          occurredAt: message.createdAt,
        },
      ],
    ]);
  });

  it("announces nothing on a retry with the same clientMessageId", async () => {
    const { send, group, notifications, hints } = await groupSetup();
    const command = { ...text("c-1"), conversationId: group.id };
    await send.execute(command);
    await send.execute(command);

    expect(notifications.notify).toHaveBeenCalledTimes(1);
    expect(hints.publishToConversation).toHaveBeenCalledTimes(1);
  });

  it("announces nothing for a send an outsider or an archived DM is refused", async () => {
    const { send, dm, chat, notifications, hints } = await directSetup();
    await expect(
      send.execute({
        ...text("c-1"),
        callerId: OUTSIDER,
        conversationId: dm.id,
      })
    ).rejects.toBeInstanceOf(NotFoundError);
    chat.departed.add(dm.id);
    await expect(
      send.execute({ ...text("c-2"), conversationId: dm.id })
    ).rejects.toBeInstanceOf(NotFoundError);

    expect(notifications.notify).not.toHaveBeenCalled();
    expect(hints.publishToConversation).not.toHaveBeenCalled();
  });

  it("still stores and returns the message when the notification or a hint fails", async () => {
    const { send, group, notifications, hints, chat } = await groupSetup();
    notifications.notify.mockRejectedValue(new Error("database down"));
    hints.publishToConversation.mockRejectedValue(new Error("hub down"));

    const message = await send.execute({
      ...text("c-1"),
      conversationId: group.id,
    });

    expect(chat.messages).toEqual([message]);
    // The message hint does not depend on the notification.
    expect(hints.publishToConversation).toHaveBeenCalledTimes(1);
  });
});

describe("SendMessageUseCase with a HELP message (F20)", () => {
  const snapshot = {
    lat: 10.762622,
    lon: 106.660172,
    accuracy: 12.5,
    capturedAt: new Date("2026-12-01T08:59:00.000Z"),
  };
  type Help = { body: string; location: typeof snapshot | null };
  const help: Help = { body: "Please call me", location: snapshot };

  async function sendHelp(content: Help, callerId = ALICE) {
    const ctx = setup();
    const group = await ctx.getGroup.execute(ALICE, FAMILY);
    const sendIt = (what: Help, caller = callerId) =>
      ctx.send.execute({
        callerId: caller,
        conversationId: group.id,
        clientMessageId: "cmid-help",
        content: { type: "HELP", ...what },
      });
    return { ...ctx, group, sendIt, first: await sendIt(content) };
  }

  it("stores the text with the location snapshot as sent", async () => {
    const { first } = await sendHelp(help);

    expect(first).toMatchObject({ type: "HELP", ...help });
  });

  it("stores the text alone when no location is attached", async () => {
    const { first } = await sendHelp({ ...help, location: null });

    expect(first).toMatchObject({
      type: "HELP",
      body: "Please call me",
      location: null,
    });
  });

  it("returns the stored message on a duplicate send", async () => {
    const { first, sendIt, chat } = await sendHelp(help);

    await expect(sendIt({ ...help })).resolves.toEqual(first);
    expect(chat.messages).toHaveLength(1);
  });

  it.each<[string, Help]>([
    ["another text", { ...help, body: "Never mind" }],
    ["a moved location", { ...help, location: { ...snapshot, lat: 10.8 } }],
    ["the location removed", { ...help, location: null }],
  ])("rejects a resend with %s", async (_case, changed) => {
    const { sendIt, chat } = await sendHelp(help);

    await expect(sendIt(changed)).rejects.toBeInstanceOf(
      ClientMessageIdReusedError
    );
    expect(chat.messages).toHaveLength(1);
    expect(chat.messages[0]).toMatchObject(help);
  });

  it("rejects a resend that adds a location to a message stored without one", async () => {
    const { sendIt } = await sendHelp({ ...help, location: null });

    await expect(sendIt(help)).rejects.toBeInstanceOf(
      ClientMessageIdReusedError
    );
  });

  it("rejects a location captured more than 5 minutes in the future", async () => {
    const future = new Date(NOW.getTime() + 5 * 60 * 1000 + 1);

    await expect(
      sendHelp({ ...help, location: { ...snapshot, capturedAt: future } })
    ).rejects.toBeInstanceOf(ValidationError);
  });

  it("gets its own inbox notification about the message, never the collapsed group row, and not again on a duplicate", async () => {
    const { first, sendIt, group, notifications, hints } = await sendHelp(help);
    await sendIt({ ...help });

    // No recipientIds: the whole family but the sender. The entity is the
    // message, so two help messages are two rows.
    expect(notifications.notify.mock.calls).toEqual([
      [
        {
          type: "HELP_REQUESTED",
          familyId: FAMILY,
          actorId: ALICE,
          entityId: first.id,
          parentId: group.id,
          occurredAt: first.createdAt,
        },
      ],
    ]);
    expect(hints.publishToConversation).toHaveBeenCalledTimes(1);
  });

  it("goes to the family group only: a direct conversation refuses it", async () => {
    const { send, chat, notifications } = setup();
    const dm: ConversationRecord = {
      id: "dm-1",
      familyId: FAMILY,
      type: "DIRECT",
      createdAt: new Date(0),
    };
    chat.conversations.push(dm);
    chat.conversationMembers.add(`${dm.id}:${ALICE}`);
    const sendTo = (callerId: string) =>
      send.execute({
        callerId,
        conversationId: dm.id,
        clientMessageId: "cmid-help",
        content: { type: "HELP", ...help },
      });

    await expect(sendTo(ALICE)).rejects.toBeInstanceOf(ValidationError);
    // Membership is still checked first: an outsider learns nothing about the DM.
    await expect(sendTo(OUTSIDER)).rejects.toBeInstanceOf(NotFoundError);
    expect(chat.messages).toHaveLength(0);
    expect(notifications.notify).not.toHaveBeenCalled();
  });

  it("gives an outsider the same not-found and stores nothing", async () => {
    const { sendIt, chat } = await sendHelp(help);

    await expect(sendIt(help, OUTSIDER)).rejects.toBeInstanceOf(NotFoundError);
    expect(chat.messages).toHaveLength(1);
    expect(chat.messages[0]?.senderId).toBe(ALICE);
  });
});

describe("SendMessageUseCase with a PHOTO (F18)", () => {
  const MEDIA = "44444444-4444-4444-8444-444444444444";

  async function sendPhoto(mediaId = MEDIA, callerId = ALICE) {
    const ctx = setup();
    const group = await ctx.getGroup.execute(ALICE, FAMILY);
    const sendIt = (id = mediaId, caller = callerId) =>
      ctx.send.execute({
        callerId: caller,
        conversationId: group.id,
        clientMessageId: "cmid-photo",
        content: { type: "PHOTO", mediaId: id },
      });
    return { ...ctx, group, sendIt };
  }

  it("stores the media id with no text", async () => {
    const { sendIt, media } = await sendPhoto();
    media.owned.add(`${FAMILY}:${ALICE}:${MEDIA}`);

    await expect(sendIt()).resolves.toMatchObject({
      type: "PHOTO",
      body: null,
      mediaId: MEDIA,
      location: null,
    });
  });

  it("returns the stored message on a retry with the same media id", async () => {
    const { sendIt, chat, media } = await sendPhoto();
    media.owned.add(`${FAMILY}:${ALICE}:${MEDIA}`);
    const first = await sendIt();

    await expect(sendIt()).resolves.toEqual(first);
    expect(chat.messages).toHaveLength(1);
  });

  it("accepts a retry whose media id is the stored UUID in another case", async () => {
    const mixedCase = "9F3B6C1E-2A4D-4E5F-8A7B-0C1D2E3F4A5B";
    const { sendIt, chat, media } = await sendPhoto(mixedCase);
    media.owned.add(`${FAMILY}:${ALICE}:${mixedCase.toLowerCase()}`);

    const upper = await sendIt(mixedCase);
    await expect(sendIt(mixedCase)).resolves.toEqual(upper);
    expect(upper.mediaId).toBe(mixedCase.toLowerCase());
    expect(chat.messages).toHaveLength(1);
  });

  it("rejects a resend with another media id", async () => {
    const { sendIt, media } = await sendPhoto();
    media.owned.add(`${FAMILY}:${ALICE}:${MEDIA}`);
    media.owned.add(`${FAMILY}:${ALICE}:55555555-5555-4555-8555-555555555555`);
    await sendIt();

    await expect(
      sendIt("55555555-5555-4555-8555-555555555555")
    ).rejects.toBeInstanceOf(ClientMessageIdReusedError);
  });

  it.each([
    ["someone else's photo", "another uploader", FAMILY],
    ["a photo from another family", ALICE, "family-2"],
  ])(
    "returns not found for %s and stores nothing",
    async (_case, uploader, family) => {
      const { sendIt, media, chat } = await sendPhoto();
      media.owned.add(`${family}:${uploader}:${MEDIA}`);

      await expect(sendIt()).rejects.toBeInstanceOf(NotFoundError);
      expect(chat.messages).toHaveLength(0);
    }
  );

  it("goes to a direct conversation too", async () => {
    const ctx = setup();
    const BOB = "bob";
    ctx.families.active.add(`${FAMILY}:${BOB}`);
    const dm = await ctx.chat.findOrCreateDirect(FAMILY, ALICE, BOB);
    ctx.chat.conversationMembers.add(`${dm.id}:${ALICE}`);
    ctx.chat.conversationMembers.add(`${dm.id}:${BOB}`);
    ctx.media.owned.add(`${FAMILY}:${ALICE}:${MEDIA}`);

    await expect(
      ctx.send.execute({
        callerId: ALICE,
        conversationId: dm.id,
        clientMessageId: "cmid-dm",
        content: { type: "PHOTO", mediaId: MEDIA },
      })
    ).resolves.toMatchObject({ type: "PHOTO", mediaId: MEDIA });
  });
});

describe("MarkConversationReadUseCase (F19)", () => {
  it("marks the caller's inbox rows about the conversation read, by its stored id", async () => {
    const { getGroup, markRead, notifications } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    await markRead.execute(ALICE, group.id.toUpperCase());

    expect(notifications.conversationRead.mock.calls).toEqual([
      [ALICE, group.id],
    ]);
  });

  it("hides the conversation from an outsider and from a member who left, and reads nothing", async () => {
    const { getGroup, markRead, notifications, families } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    await expect(markRead.execute(OUTSIDER, group.id)).rejects.toBeInstanceOf(
      NotFoundError
    );
    families.active.delete(`${FAMILY}:${ALICE}`);
    await expect(markRead.execute(ALICE, group.id)).rejects.toBeInstanceOf(
      NotFoundError
    );

    expect(notifications.conversationRead).not.toHaveBeenCalled();
  });
});
