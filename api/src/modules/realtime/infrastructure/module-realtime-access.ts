import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import { ConversationAccessPolicy } from "../../chat/application/chat.use-cases.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { ListMyFamiliesUseCase } from "../../family/application/family-management.use-cases.js";
import { RealtimeAccess } from "../application/realtime-access.js";

/**
 * Answers membership questions through the family and chat modules' own access
 * policies, so the realtime module applies exactly the rules REST applies.
 */
@Injectable()
export class ModuleRealtimeAccess extends RealtimeAccess {
  constructor(
    private readonly myFamilies: ListMyFamiliesUseCase,
    private readonly families: FamilyAccessPolicy,
    private readonly conversations: ConversationAccessPolicy
  ) {
    super();
  }

  async listFamilyIds(profileId: string) {
    return (await this.myFamilies.execute(profileId)).map(({ id }) => id);
  }

  async canReadFamily(profileId: string, familyId: string) {
    const family = await nullIfNotFound(
      this.families.getFamilyForActiveMember(profileId, familyId)
    );
    return family !== null;
  }

  async canReadConversation(
    profileId: string,
    conversationId: string,
    familyId: string
  ) {
    const conversation = await nullIfNotFound(
      this.conversations.requireMember(profileId, conversationId)
    );
    return conversation?.familyId === familyId;
  }
}

/** A policy's NotFoundError means "no access"; any other error propagates. */
async function nullIfNotFound<T>(check: Promise<T>): Promise<T | null> {
  try {
    return await check;
  } catch (error) {
    if (error instanceof NotFoundError) return null;
    throw error;
  }
}
