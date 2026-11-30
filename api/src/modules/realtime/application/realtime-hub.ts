import { Injectable, Logger } from "@nestjs/common";
import {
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
import { conversationRoom, familyRoom } from "./realtime-memberships.js";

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
  implements FamilyRoomEviction, SessionDisconnector
{
  private readonly logger = new Logger(RealtimeHub.name);
  private readonly connections = new Map<HintSocket, Connection>();
  private readonly rooms = new Map<string, Set<HintSocket>>();
  private readonly byProfile = new Map<string, Set<HintSocket>>();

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

  /** Returns false when the socket disconnected while its rooms were loading. */
  join(socket: HintSocket, rooms: string[]): boolean {
    const connection = this.connections.get(socket);
    if (!connection) return false;
    for (const room of rooms) {
      if (connection.evicted.has(room)) continue;
      connection.rooms.add(room);
      this.add(this.rooms, room, socket);
    }
    return true;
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

  evictFromFamily(profileId: string, familyId: string) {
    const room = familyRoom(familyId);
    for (const socket of this.byProfile.get(profileId) ?? []) {
      const connection = this.connections.get(socket)!;
      connection.evicted.add(room);
      connection.rooms.delete(room);
      this.remove(this.rooms, room, socket);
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
