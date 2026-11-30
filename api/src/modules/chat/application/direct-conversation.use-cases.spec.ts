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
  MessageRecord,
} from "./chat.repository.js";
import { ConversationAccessPolicy } from "./chat.use-cases.js";
import {
  ListDirectConversationsUseCase,
  OpenDirectConversationUseCase,
} from "./direct-conversation.use-cases.js";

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
    return Promise.resolve(this.conversations.find((c) => c.id === id) ?? null);
  }

  findOrCreateGroup(): Promise<ConversationRecord> {
    throw new Error("unused");
  }

  insertMessageOnce(): Promise<MessageRecord> {
    throw new Error("unused");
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
  return {
    families,
    chat,
    open: new OpenDirectConversationUseCase(chat, policy),
    list: new ListDirectConversationsUseCase(chat, policy),
    access: new ConversationAccessPolicy(chat, policy),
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
