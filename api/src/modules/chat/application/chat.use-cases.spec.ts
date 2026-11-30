import {
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  FamilyRepository,
  FamilySummary,
} from "../../family/application/family.repository.js";
import {
  ChatRepository,
  ConversationRecord,
  DirectConversationRecord,
  MessagePosition,
  MessageRecord,
  NewTextMessage,
  StoredMessage,
} from "./chat.repository.js";
import {
  ClientMessageIdReusedError,
  ConversationAccessPolicy,
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  SendMessageUseCase,
} from "./chat.use-cases.js";
import { fakeChatPorts } from "./fake-ports.js";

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
}

class FakeChat extends ChatRepository {
  readonly conversations: ConversationRecord[] = [];
  readonly messages: MessageRecord[] = [];
  private tick = 0;

  findOrCreateGroup(familyId: string): Promise<ConversationRecord> {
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

  // DIRECT conversations are covered in direct-conversation.use-cases.spec.ts.
  findOrCreateDirect(): Promise<ConversationRecord> {
    throw new Error("unused");
  }

  isActiveParticipant(): Promise<boolean> {
    throw new Error("unused");
  }

  listDirectForUser(): Promise<DirectConversationRecord[]> {
    throw new Error("unused");
  }

  listParticipantIds(): Promise<string[]> {
    throw new Error("unused");
  }

  listForMember(): Promise<ConversationRecord[]> {
    throw new Error("unused");
  }

  findConversation(id: string): Promise<ConversationRecord | null> {
    return Promise.resolve(this.conversations.find((c) => c.id === id) ?? null);
  }

  insertMessageOnce(message: NewTextMessage): Promise<StoredMessage> {
    let stored = this.messages.find(
      (m) =>
        m.senderId === message.senderId &&
        m.clientMessageId === message.clientMessageId
    );
    const created = !stored;
    if (!stored) {
      this.tick += 1;
      stored = {
        ...message,
        id: `00000000-0000-4000-8000-${String(this.tick).padStart(12, "0")}`,
        type: "TEXT",
        // Two messages share each timestamp so the id tie-break is exercised.
        createdAt: new Date(Math.ceil(this.tick / 2) * 1000),
      };
      this.messages.push(stored);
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

function setup() {
  const families = new FakeFamilies();
  families.active.add(`${FAMILY}:${ALICE}`);
  const chat = new FakeChat();
  const policy = new FamilyAccessPolicy(families);
  const access = new ConversationAccessPolicy(chat, policy);
  const ports = fakeChatPorts();
  return {
    families,
    chat,
    ports,
    getGroup: new GetGroupConversationUseCase(chat, policy, ports.rooms),
    send: new SendMessageUseCase(
      chat,
      access,
      ports.transactions,
      ports.notifications,
      ports.hints
    ),
    list: new ListMessagesUseCase(chat, access, ports.notifications),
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
    const { getGroup, chat, ports } = setup();

    await expect(getGroup.execute(OUTSIDER, FAMILY)).rejects.toBeInstanceOf(
      NotFoundError
    );
    expect(chat.conversations).toHaveLength(0);
    expect(ports.joined).toEqual([]);
  });

  it("puts the family's connected sockets in the group room", async () => {
    const { getGroup, ports } = setup();

    const group = await getGroup.execute(ALICE, FAMILY);

    expect(ports.joined).toEqual([
      { conversationId: group.id, familyId: FAMILY, profileIds: undefined },
    ]);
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
      body: overrides.body ?? "hi",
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

  it("hints the conversation room with ids only after the message is stored", async () => {
    const { getGroup, send: useCase, ports } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    const message = await send(useCase, group.id);

    expect(ports.published).toEqual([
      {
        conversationId: group.id,
        hint: {
          type: "message.created",
          familyId: FAMILY,
          conversationId: group.id,
          messageId: message.id,
          occurredAt: message.createdAt,
        },
      },
    ]);
  });

  it("adds the message to the family's collapsed GROUP_MESSAGES row", async () => {
    const { getGroup, send: useCase, ports } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    const message = await send(useCase, group.id);

    expect(ports.notified).toEqual([
      {
        type: "GROUP_MESSAGES",
        familyId: FAMILY,
        actorId: ALICE,
        entityId: group.id,
        occurredAt: message.createdAt,
      },
    ]);
  });

  it("neither hints nor notifies again on an idempotent replay", async () => {
    const { getGroup, send: useCase, ports } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);

    await send(useCase, group.id);
    await send(useCase, group.id);

    expect(ports.published).toHaveLength(1);
    expect(ports.notified).toHaveLength(1);
  });

  it("does not hint when the transaction fails", async () => {
    const { getGroup, send: useCase, ports } = setup();
    const group = await getGroup.execute(ALICE, FAMILY);
    ports.failNotifications();

    await expect(send(useCase, group.id)).rejects.toThrow("notify failed");
    expect(ports.published).toEqual([]);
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
        body: `m${i}`,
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

  it("hides the history from an outsider and opens nothing", async () => {
    const { list, group, ports } = await withMessages(1);

    await expect(list.execute(OUTSIDER, group.id, {})).rejects.toBeInstanceOf(
      NotFoundError
    );
    expect(ports.opened).toEqual([]);
  });

  it("marks the conversation opened when the first page is read, not older pages", async () => {
    const { list, group, ports } = await withMessages(3);

    const first = await list.execute(ALICE, group.id, { limit: 2 });
    await list.execute(ALICE, group.id, { cursor: first.nextCursor! });

    expect(ports.opened).toEqual([
      { recipientId: ALICE, conversationId: group.id },
    ]);
  });
});
