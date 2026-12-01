/** What the realtime module needs from the family module: active memberships only. */
export abstract class ActiveFamilyMemberships {
  abstract listActiveFamilyIds(profileId: string): Promise<string[]>;
}

/** What the realtime module needs from the chat module. */
export abstract class ConversationMemberships {
  abstract listActiveConversationIds(profileId: string): Promise<string[]>;
}

export const familyRoom = (familyId: string) => `family:${familyId}`;
export const conversationRoom = (conversationId: string) =>
  `conversation:${conversationId}`;
