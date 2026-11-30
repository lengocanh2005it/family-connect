import { NotFoundError } from "../../../shared/domain-error.js";
import { ChatAttachmentAccess } from "./chat-attachment-access.js";
import type { ChatRepository } from "./chat.repository.js";
import type { ConversationAccessPolicy } from "./chat.use-cases.js";

/** Alice reads the group; only Bob reads the DM; the photo's chats are given. */
function accessWith(conversations: string[]) {
  const chat = {
    listConversationsWithMedia: () => Promise.resolve(conversations),
  } as unknown as ChatRepository;
  const readers: Record<string, string[]> = {
    group: ["alice", "bob"],
    dm: ["bob"],
  };
  const policy = {
    requireMember: (userId: string, conversationId: string) =>
      readers[conversationId]?.includes(userId)
        ? Promise.resolve({ id: conversationId })
        : Promise.reject(new NotFoundError("Not found")),
  } as unknown as ConversationAccessPolicy;
  return new ChatAttachmentAccess(chat, policy);
}

describe("ChatAttachmentAccess", () => {
  it("does not claim a photo that was never sent in chat", async () => {
    await expect(accessWith([]).canRead("m", "alice")).resolves.toBe(
      "NOT_ATTACHED"
    );
  });

  it("allows whoever may read a conversation the photo was sent in", async () => {
    await expect(accessWith(["dm"]).canRead("m", "bob")).resolves.toBe(
      "ALLOWED"
    );
    await expect(
      accessWith(["dm", "group"]).canRead("m", "alice")
    ).resolves.toBe("ALLOWED");
  });

  it("denies a family member outside the DM it was sent in", async () => {
    await expect(accessWith(["dm"]).canRead("m", "alice")).resolves.toBe(
      "DENIED"
    );
  });
});
