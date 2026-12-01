import {
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { FamilyManagementRepository } from "../../family/application/family-management.repository.js";
import { ListMyFamiliesUseCase } from "../../family/application/family-management.use-cases.js";
import {
  FamilyRepository,
  FamilySummary,
} from "../../family/application/family.repository.js";
import {
  ChatRepository,
  ConversationRecord,
  DirectConversationRecord,
  MessageRecord,
  NewMessage,
  StoredMessage,
} from "./chat.repository.js";
import {
  ConversationAccessPolicy,
  ListMemberConversationsUseCase,
  SendMessageUseCase,
} from "./chat.use-cases.js";
import {
  ListDirectConversationsUseCase,
  OpenDirectConversationUseCase,
} from "./direct-conversation.use-cases.js";
import { fakeChatPorts, toRecord } from "./fake-ports.js";

class FakeFamilies extends FamilyRepository {
  readonly active = new Set<string>();

  findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null> {
    // Like PostgreSQL's uuid type: lookup ignores case, the row is canonical.
    const id = familyId.toLowerCase();
    return Promise.resolve(
      this.active.has(`${id}:${profileId}`) ? { id, name: "Family" } : null
    );
  }
}

/** Only the DIRECT side of the repository; the rest is unused here. */
class FakeDirectChat extends ChatRepository {
  readonly conversations: (ConversationRecord & { pairKey: string })[] = [];
  /** `${conversationId}:${userId}` → left? */
  readonly participants = new Map<string, boolean>();

  findOrCreateDirect(
    familyId: string,
    pairKey: string,
    userIds: [string, string]
  ): Promise<ConversationRecord> {
    let found = this.conversations.find(
      (c) => c.familyId === familyId && c.pairKey === pairKey
    );
    if (!found) {
      found = {
        id: `dm-${this.conversations.length + 1}`,
        familyId,
        type: "DIRECT",
        pairKey,
        createdAt: new Date(this.conversations.length * 1000),
      };
      this.conversations.push(found);
    }
    for (const user of userIds)
      this.participants.set(`${found.id}:${user}`, false);
    return Promise.resolve(found);
  }

  isActiveParticipant(conversationId: string, userId: string) {
    return Promise.resolve(
      this.participants.get(`${conversationId}:${userId}`) === false
    );
  }

  listDirectForUser(
    familyId: string,
    userId: string
  ): Promise<DirectConversationRecord[]> {
    return Promise.resolve(
      this.conversations
        .filter((c) => c.familyId === familyId)
        .filter((c) => this.participants.get(`${c.id}:${userId}`) === false)
        .map(({ pairKey, ...c }) => ({
          ...c,
          peerUserId: pairKey.split(":").find((id) => id !== userId)!,
        }))
        .reverse()
    );
  }

  findConversation(id: string): Promise<ConversationRecord | null> {
    return Promise.resolve(
      this.conversations.find((c) => c.id === id.toLowerCase()) ?? null
    );
  }

  findOrCreateGroup(): Promise<ConversationRecord> {
    throw new Error("unused");
  }

  listParticipantIds(conversationId: string): Promise<string[]> {
    return Promise.resolve(
      [...this.participants]
        .filter(([key, left]) => key.startsWith(`${conversationId}:`) && !left)
        .map(([key]) => key.split(":")[1])
    );
  }

  listForMember(
    userId: string,
    familyIds: string[]
  ): Promise<ConversationRecord[]> {
    return Promise.resolve(
      this.conversations
        .filter((c) => familyIds.includes(c.familyId))
        .filter((c) => this.participants.get(`${c.id}:${userId}`) === false)
    );
  }

  // Idempotency is covered in chat.use-cases.spec.ts.
  insertMessageOnce(message: NewMessage): Promise<StoredMessage> {
    const stored = toRecord(
      message,
      "00000000-0000-4000-8000-000000000001",
      new Date(0)
    );
    return Promise.resolve({ message: stored, created: true });
  }

  listMessages(): Promise<MessageRecord[]> {
    throw new Error("unused");
  }
}

const FAMILY = "family-1";
const [ALICE, BOB, CAROL, MALLORY] = ["alice", "bob", "carol", "mallory"];

function setup() {
  const families = new FakeFamilies();
  for (const user of [ALICE, BOB, CAROL])
    families.active.add(`${FAMILY}:${user}`);
  const chat = new FakeDirectChat();
  const policy = new FamilyAccessPolicy(families);
  const access = new ConversationAccessPolicy(chat, policy);
  const ports = fakeChatPorts();
  return {
    families,
    chat,
    ports,
    open: new OpenDirectConversationUseCase(chat, policy, ports.rooms),
    list: new ListDirectConversationsUseCase(chat, policy),
    access,
    send: new SendMessageUseCase(
      chat,
      access,
      ports.transactions,
      ports.notifications,
      ports.hints,
      ports.media,
      ports.clock
    ),
  };
}

describe("OpenDirectConversationUseCase", () => {
  it("returns the same conversation whichever member opens it", async () => {
    const { open, chat } = setup();

    const fromAlice = await open.execute(ALICE, FAMILY, BOB);
    const fromBob = await open.execute(BOB, FAMILY, ALICE);

    expect(fromBob.id).toBe(fromAlice.id);
    expect(fromAlice).toMatchObject({ type: "DIRECT", peerUserId: BOB });
    expect(fromBob.peerUserId).toBe(ALICE);
    expect(chat.conversations).toHaveLength(1);
  });

  it("puts both participants' connected sockets in the conversation room", async () => {
    const { open, ports } = setup();

    const dm = await open.execute(ALICE, FAMILY, BOB);

    expect(ports.joined).toEqual([
      { conversationId: dm.id, familyId: FAMILY, profileIds: [ALICE, BOB] },
    ]);
  });

  it("uses the canonical id of the other member, whatever case the client sent", async () => {
    const { open, ports } = setup();

    // Postgres compares UUIDs case-insensitively, but profile ids, socket
    // rooms and the client's cache all use the lowercase form.
    const dm = await open.execute(ALICE, FAMILY, BOB.toUpperCase());

    expect(dm.peerUserId).toBe(BOB);
    expect(ports.joined).toEqual([
      { conversationId: dm.id, familyId: FAMILY, profileIds: [ALICE, BOB] },
    ]);
  });

  it("uses the stored family id, whatever case the client sent", async () => {
    const { open, list, ports } = setup();

    const dm = await open.execute(ALICE, FAMILY.toUpperCase(), BOB);

    expect(dm.familyId).toBe(FAMILY);
    expect(ports.joined).toEqual([
      { conversationId: dm.id, familyId: FAMILY, profileIds: [ALICE, BOB] },
    ]);
    expect(
      (await list.execute(ALICE, FAMILY.toUpperCase())).map((c) => c.id)
    ).toEqual([dm.id]);
  });

  it("lets a participant in with an upper-case conversation id", async () => {
    const { open, access } = setup();
    const dm = await open.execute(ALICE, FAMILY, BOB);

    await expect(
      access.requireMember(BOB, dm.id.toUpperCase())
    ).resolves.toMatchObject({ id: dm.id });
  });

  it("rejects a conversation with yourself", async () => {
    const { open } = setup();

    await expect(open.execute(ALICE, FAMILY, ALICE)).rejects.toBeInstanceOf(
      ValidationError
    );
  });

  it.each([
    ["the caller is an outsider", MALLORY, ALICE],
    ["the other user is an outsider", ALICE, MALLORY],
  ])(
    "returns not found when %s and creates nothing",
    async (_c, caller, peer) => {
      const { open, chat } = setup();

      await expect(open.execute(caller, FAMILY, peer)).rejects.toBeInstanceOf(
        NotFoundError
      );
      expect(chat.conversations).toHaveLength(0);
    }
  );

  it("returns not found when the other user is no longer active", async () => {
    const { open, families } = setup();
    families.active.delete(`${FAMILY}:${BOB}`);

    await expect(open.execute(ALICE, FAMILY, BOB)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });
});

describe("DIRECT conversation access", () => {
  it("lets both participants in and keeps other family members out", async () => {
    const { open, access } = setup();
    const dm = await open.execute(ALICE, FAMILY, BOB);

    await expect(access.requireMember(BOB, dm.id)).resolves.toMatchObject({
      id: dm.id,
    });
    await expect(access.requireMember(CAROL, dm.id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("closes the conversation to a participant who left or became inactive", async () => {
    const { open, access, chat, families } = setup();
    const dm = await open.execute(ALICE, FAMILY, BOB);

    chat.participants.set(`${dm.id}:${BOB}`, true);
    await expect(access.requireMember(BOB, dm.id)).rejects.toBeInstanceOf(
      NotFoundError
    );
    families.active.delete(`${FAMILY}:${ALICE}`);
    await expect(access.requireMember(ALICE, dm.id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });
});

describe("ListDirectConversationsUseCase", () => {
  it("lists only the caller's conversations, newest first", async () => {
    const { open, list } = setup();
    await open.execute(ALICE, FAMILY, BOB);
    await open.execute(ALICE, FAMILY, CAROL);
    await open.execute(BOB, FAMILY, CAROL);

    const mine = await list.execute(ALICE, FAMILY);

    expect(mine.map((c) => c.peerUserId)).toEqual([CAROL, BOB]);
  });

  it("hides the list from an outsider", async () => {
    const { list } = setup();

    await expect(list.execute(MALLORY, FAMILY)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });
});

describe("Sending a direct message", () => {
  it("notifies the other participant with DM_RECEIVED", async () => {
    const { open, send, ports } = setup();
    const dm = await open.execute(ALICE, FAMILY, BOB);

    const message = await send.execute({
      callerId: ALICE,
      conversationId: dm.id,
      clientMessageId: "cmid-1",
      content: { type: "TEXT", body: "hi" },
    });

    expect(ports.notified).toEqual([
      {
        type: "DM_RECEIVED",
        familyId: FAMILY,
        actorId: ALICE,
        entityId: message.id,
        parentId: dm.id,
        recipientIds: [BOB],
        occurredAt: message.createdAt,
      },
    ]);
  });
});

describe("ListMemberConversationsUseCase", () => {
  it("lists conversations only in the profile's active families", async () => {
    const { open, chat, families } = setup();
    families.active.add(`family-2:${ALICE}`);
    families.active.add(`family-2:${BOB}`);
    const dm = await open.execute(ALICE, FAMILY, BOB);
    await open.execute(ALICE, "family-2", BOB);
    await open.execute(BOB, FAMILY, CAROL);
    const myFamilies = new ListMyFamiliesUseCase({
      listForProfile: () =>
        Promise.resolve([{ id: FAMILY, name: "Family", role: "MEMBER" }]),
    } as unknown as FamilyManagementRepository);

    const list = new ListMemberConversationsUseCase(chat, myFamilies);

    expect(await list.execute(ALICE)).toEqual([
      { conversationId: dm.id, familyId: FAMILY },
    ]);
  });
});
