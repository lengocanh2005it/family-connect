import { Injectable } from "@nestjs/common";
import { ConversationMemberships } from "../application/realtime-memberships.js";

/**
 * TODO(#28, after chat #27 lands): replace with an adapter over the chat module's
 * application port that lists the conversations where the profile has not left.
 * Until then no socket joins a conversation room, so `message.created` reaches nobody.
 */
@Injectable()
export class NoConversationMemberships extends ConversationMemberships {
  async listActiveConversationIds(_profileId: string): Promise<string[]> {
    return [];
  }
}
