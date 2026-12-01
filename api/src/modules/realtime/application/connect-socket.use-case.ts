import { Injectable } from "@nestjs/common";
import { RealtimeHub, type HintSocket } from "./realtime-hub.js";
import {
  ActiveFamilyMemberships,
  ConversationMemberships,
} from "./realtime-memberships.js";

/** Puts a new socket in the rooms its profile may hear, then tells the client it is ready. */
@Injectable()
export class ConnectSocketUseCase {
  constructor(
    private readonly hub: RealtimeHub,
    private readonly families: ActiveFamilyMemberships,
    private readonly conversations: ConversationMemberships
  ) {}

  async execute(socket: HintSocket, profileId: string, sessionId: string) {
    this.hub.register(socket, profileId, sessionId);
    const [familyIds, conversations] = await Promise.all([
      this.families.listActiveFamilyIds(profileId),
      this.conversations.listActiveConversations(profileId),
    ]);
    if (this.hub.join(socket, familyIds, conversations)) {
      socket.send(JSON.stringify({ event: "ready" }));
    }
  }
}
