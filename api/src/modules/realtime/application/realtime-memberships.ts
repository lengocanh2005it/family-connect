/** What the realtime module needs from the family module: active memberships only. */
export abstract class ActiveFamilyMemberships {
  abstract listActiveFamilyIds(profileId: string): Promise<string[]>;
}

export type ConversationMembership = {
  conversationId: string;
  familyId: string;
};

/**
 * What the realtime module needs from the chat module: the group chats of the
 * profile's active families and the direct conversations it has not left.
 */
export abstract class ConversationMemberships {
  abstract listActiveConversations(
    profileId: string
  ): Promise<ConversationMembership[]>;
}

export const familyRoom = (familyId: string) => `family:${familyId}`;
export const conversationRoom = (conversationId: string) =>
  `conversation:${conversationId}`;
