import { Injectable, Logger } from "@nestjs/common";
import { HintPublisher } from "./hint-publisher.js";
import {
  toWireHint,
  type ConversationHint,
  type FamilyHint,
  type Hint,
  type ProfileHint,
} from "./hint.js";
import { RealtimeAccess } from "./realtime-access.js";
import { RealtimeEvictionPort } from "./realtime-eviction.port.js";

/** What the hub needs from a socket: a way to send a text frame. */
export interface HintSocket {
  send(data: string): void;
}

/** Who may receive one hint, and what an answer does to a socket's rooms. */
type Audience = {
  mayRead(profileId: string): Promise<boolean>;
  /** The check said no: leave the rooms that access granted. */
  revoke(socket: HintSocket): void;
  /** The check said yes: join any room it grants; false skips this socket. */
  admit(socket: HintSocket): boolean;
};

/** Each joined room, with the family it belongs to (null for the profile room). */
type Connection = { profileId: string; rooms: Map<string, string | null> };

const familyRoom = (id: string) => `family:${id}`;
const conversationRoom = (id: string) => `conversation:${id}`;
const profileRoom = (id: string) => `profile:${id}`;

/**
 * In-memory rooms for one API process (the MVP runs a single instance).
 *
 * A room only narrows who might receive a hint. Before each delivery the hub asks
 * `RealtimeAccess` again, once per profile, and a profile that fails the check
 * leaves the room. So a socket leaves a family's rooms as soon as its membership
 * ends, without any leave or remove flow having to notify the hub.
 */
@Injectable()
export class RealtimeHub extends HintPublisher implements RealtimeEvictionPort {
  private readonly logger = new Logger(RealtimeHub.name);
  private readonly connections = new Map<HintSocket, Connection>();
  private readonly rooms = new Map<string, Set<HintSocket>>();

  constructor(private readonly access: RealtimeAccess) {
    super();
  }

  /**
   * Puts the socket in its family rooms and its profile room. Returns false when
   * the socket disconnected while its rooms were loading. Conversation rooms are
   * joined on the first hint the profile passes the conversation check for.
   */
  async connect(socket: HintSocket, profileId: string): Promise<boolean> {
    const connection: Connection = { profileId, rooms: new Map() };
    this.connections.set(socket, connection);
    const familyIds = await this.access.listFamilyIds(profileId);
    if (this.connections.get(socket) !== connection) return false;
    for (const id of familyIds) this.join(socket, familyRoom(id), id);
    this.join(socket, profileRoom(profileId), null);
    return true;
  }

  disconnect(socket: HintSocket) {
    const connection = this.connections.get(socket);
    if (!connection) return;
    for (const room of [...connection.rooms.keys()]) this.leave(socket, room);
    this.connections.delete(socket);
  }

  async evictFromFamily(userId: string, familyId: string): Promise<void> {
    // Connections opened during the access check may belong to a rejoined Member.
    const connections = [...this.connections];
    if (await this.access.canReadFamily(userId, familyId)) return;
    for (const [socket, connection] of connections) {
      if (
        connection.profileId === userId &&
        this.connections.get(socket) === connection
      ) {
        this.leaveFamily(socket, familyId);
      }
    }
  }

  roomsOf(socket: HintSocket): string[] {
    return [...(this.connections.get(socket)?.rooms.keys() ?? [])];
  }

  async publishToFamily(hint: FamilyHint) {
    await this.deliver(
      hint,
      this.members(familyRoom(hint.familyId)),
      this.familyAudience(hint.familyId)
    );
  }

  async publishToConversation(hint: ConversationHint) {
    const room = conversationRoom(hint.conversationId);
    const family = this.familyAudience(hint.familyId);
    // Candidates are the family's sockets and those already in the room; each
    // must still read the conversation, and it must belong to the hint's family.
    await this.deliver(
      hint,
      [...this.members(familyRoom(hint.familyId)), ...this.members(room)],
      {
        mayRead: (profileId) =>
          this.access.canReadConversation(
            profileId,
            hint.conversationId,
            hint.familyId
          ),
        revoke: (socket) => this.leave(socket, room),
        admit: (socket) => {
          if (!family.admit(socket)) return false;
          this.join(socket, room, hint.familyId);
          return true;
        },
      }
    );
  }

  async publishToProfiles(profileIds: string[], hint: ProfileHint) {
    const sockets = [...new Set(profileIds)].flatMap((id) =>
      this.members(profileRoom(id))
    );
    const audience: Audience =
      hint.type === "notification.created"
        ? // A profile may always hear about its own inbox.
          { mayRead: async () => true, revoke: () => {}, admit: () => true }
        : this.familyAudience(hint.familyId);
    await this.deliver(hint, sockets, audience);
  }

  private familyAudience(familyId: string): Audience {
    return {
      mayRead: (profileId) => this.access.canReadFamily(profileId, familyId),
      revoke: (socket) => this.leaveFamily(socket, familyId),
      // A concurrent hint may have found the membership ended during our check.
      admit: (socket) =>
        this.connections.get(socket)?.rooms.has(familyRoom(familyId)) ?? false,
    };
  }

  private async deliver(
    hint: Hint,
    candidates: HintSocket[],
    audience: Audience
  ) {
    let frame: string;
    try {
      frame = JSON.stringify({ event: "hint", data: toWireHint(hint) });
    } catch (error) {
      // Hints are best-effort; a bad hint must not fail the caller's request.
      this.logger.error(`Dropped ${hint.type} hint: ${String(error)}`);
      return;
    }
    const byProfile = new Map<string, Set<HintSocket>>();
    for (const socket of candidates) {
      const profileId = this.connections.get(socket)?.profileId;
      if (profileId === undefined) continue;
      byProfile.set(
        profileId,
        (byProfile.get(profileId) ?? new Set()).add(socket)
      );
    }
    await Promise.all(
      [...byProfile].map(async ([profileId, sockets]) => {
        let allowed: boolean;
        try {
          allowed = await audience.mayRead(profileId);
        } catch (error) {
          // Fail closed: no answer means no hint, but not a revocation either,
          // so the socket keeps its rooms for the next hint.
          this.logger.error(`Membership check failed: ${String(error)}`);
          return;
        }
        for (const socket of sockets) {
          // The socket may have disconnected while the check ran.
          if (!this.connections.has(socket)) continue;
          if (!allowed) audience.revoke(socket);
          else if (audience.admit(socket)) this.send(socket, frame);
        }
      })
    );
  }

  private send(socket: HintSocket, frame: string) {
    try {
      socket.send(frame);
    } catch (error) {
      this.logger.warn(`Could not send a hint: ${String(error)}`);
    }
  }

  private members(room: string): HintSocket[] {
    return [...(this.rooms.get(room) ?? [])];
  }

  private join(socket: HintSocket, room: string, familyId: string | null) {
    const connection = this.connections.get(socket);
    if (!connection || connection.rooms.has(room)) return;
    connection.rooms.set(room, familyId);
    this.rooms.set(room, (this.rooms.get(room) ?? new Set()).add(socket));
  }

  private leave(socket: HintSocket, room: string) {
    this.connections.get(socket)?.rooms.delete(room);
    const sockets = this.rooms.get(room);
    sockets?.delete(socket);
    if (sockets?.size === 0) this.rooms.delete(room);
  }

  /** Leaves the family room and every conversation room of that family. */
  private leaveFamily(socket: HintSocket, familyId: string) {
    const connection = this.connections.get(socket);
    for (const [room, roomFamily] of connection?.rooms ?? []) {
      if (roomFamily === familyId) this.leave(socket, room);
    }
  }
}
