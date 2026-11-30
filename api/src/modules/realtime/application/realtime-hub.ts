import { Injectable, Logger } from "@nestjs/common";
import {
  ConversationRooms,
  FamilyRoomEviction,
  HintPublisher,
  SessionDisconnector,
} from "./hint-publisher.js";
import {
  toWireHint,
  type ConversationHint,
  type FamilyHint,
  type Hint,
  type ProfileHint,
} from "./hint.js";
import {
  conversationRoom,
  familyRoom,
  type ConversationMembership,
} from "./realtime-memberships.js";

export interface HintSocket {
  send(data: string): void;
  close(code: number, reason: string): void;
}

type Connection = {
  profileId: string;
  sessionId: string;
  rooms: Set<string>;
  /** Rooms this socket was evicted from; it never joins them again. */
  evicted: Set<string>;
};

/** In-memory rooms for one API process (the MVP runs a single instance). */
@Injectable()
export class RealtimeHub
  extends HintPublisher
  implements ConversationRooms, FamilyRoomEviction, SessionDisconnector
{
  private readonly logger = new Logger(RealtimeHub.name);
  private readonly connections = new Map<HintSocket, Connection>();
  private readonly rooms = new Map<string, Set<HintSocket>>();
  private readonly byProfile = new Map<string, Set<HintSocket>>();
  /** Conversation room -> its family, so leaving a family leaves its chats too. */
  private readonly conversationFamilies = new Map<string, string>();

  /** Called before the rooms load, so an eviction during the load is remembered. */
  register(socket: HintSocket, profileId: string, sessionId: string) {
    this.connections.set(socket, {
      profileId,
      sessionId,
      rooms: new Set(),
      evicted: new Set(),
    });
    this.add(this.byProfile, profileId, socket);
  }

  /**
   * Returns false when the socket disconnected while its rooms were loading.
   * A conversation room is joined only together with its family room.
   */
  join(
    socket: HintSocket,
    familyIds: string[],
    conversations: ConversationMembership[]
  ): boolean {
    const connection = this.connections.get(socket);
    if (!connection) return false;
    for (const familyId of familyIds) {
      this.enter(socket, connection, familyRoom(familyId));
    }
    for (const { conversationId, familyId } of conversations) {
      const room = conversationRoom(conversationId);
      this.conversationFamilies.set(room, familyId);
      if (connection.rooms.has(familyRoom(familyId))) {
        this.enter(socket, connection, room);
      }
    }
    return true;
  }

  joinConversation(
    conversationId: string,
    familyId: string,
    profileIds?: readonly string[]
  ) {
    const room = conversationRoom(conversationId);
    this.conversationFamilies.set(room, familyId);
    const only = profileIds && new Set(profileIds);
    for (const socket of this.rooms.get(familyRoom(familyId)) ?? []) {
      const connection = this.connections.get(socket)!;
      if (only && !only.has(connection.profileId)) continue;
      this.enter(socket, connection, room);
    }
  }

  disconnect(socket: HintSocket) {
    const connection = this.connections.get(socket);
    if (!connection) return;
    for (const room of connection.rooms) this.remove(this.rooms, room, socket);
    this.remove(this.byProfile, connection.profileId, socket);
    this.connections.delete(socket);
  }

  disconnectSession(sessionId: string) {
    for (const [socket, connection] of this.connections) {
      if (connection.sessionId !== sessionId) continue;
      this.disconnect(socket);
      socket.close(4001, "Session ended");
    }
  }

  /** Leaves the family room and every conversation room of that family. */
  evictFromFamily(profileId: string, familyId: string) {
    const room = familyRoom(familyId);
    for (const socket of this.byProfile.get(profileId) ?? []) {
      const connection = this.connections.get(socket)!;
      connection.evicted.add(room);
      for (const joined of [...connection.rooms]) {
        if (
          joined !== room &&
          this.conversationFamilies.get(joined) !== familyId
        ) {
          continue;
        }
        connection.rooms.delete(joined);
        this.remove(this.rooms, joined, socket);
      }
    }
  }

  publishToFamily(familyId: string, hint: FamilyHint) {
    this.send(this.rooms.get(familyRoom(familyId)), hint);
  }

  publishToConversation(conversationId: string, hint: ConversationHint) {
    this.send(this.rooms.get(conversationRoom(conversationId)), hint);
  }

  publishToProfiles(profileIds: string[], hint: ProfileHint) {
    for (const profileId of new Set(profileIds)) {
      this.send(this.byProfile.get(profileId), hint);
    }
  }

  private send(sockets: Set<HintSocket> | undefined, hint: Hint) {
    if (!sockets?.size) return;
    try {
      const frame = JSON.stringify({ event: "hint", data: toWireHint(hint) });
      for (const socket of sockets) socket.send(frame);
    } catch (error) {
      // Hints are best-effort; a failed hint must not fail the caller's request.
      this.logger.error(`Dropped ${hint.type} hint: ${String(error)}`);
    }
  }

  private enter(socket: HintSocket, connection: Connection, room: string) {
    if (connection.evicted.has(room)) return;
    connection.rooms.add(room);
    this.add(this.rooms, room, socket);
  }

  private add<K>(map: Map<K, Set<HintSocket>>, key: K, socket: HintSocket) {
    const set = map.get(key) ?? new Set();
    set.add(socket);
    map.set(key, set);
  }

  private remove<K>(map: Map<K, Set<HintSocket>>, key: K, socket: HintSocket) {
    const set = map.get(key);
    set?.delete(socket);
    if (set?.size === 0) map.delete(key);
  }
}
