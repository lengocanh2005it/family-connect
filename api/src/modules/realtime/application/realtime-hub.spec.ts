import { RealtimeAccess } from "./realtime-access.js";
import { RealtimeHub, type HintSocket } from "./realtime-hub.js";

const FAMILY = "0b8f3b4e-7a52-4b8e-9a51-2f3c4d5e6f70";
const OTHER_FAMILY = "6a1b2c3d-4e5f-4a6b-8c7d-8e9f0a1b2c3d";
const CONVERSATION = "1c9a4c5f-8b63-4c9f-8b62-3a4d5e6f7a81";
const MESSAGE = "2dab5d60-9c74-4dab-9c73-4b5e6f7a8b92";
const MOMENT = "4fcd7f82-be96-4fcd-9e95-6d7a8b9cadb4";
const NOTIFICATION = "50de8093-cfa7-40de-8fa6-7e8b9cadbec5";
const occurredAt = new Date("2026-12-02T08:30:00.000Z");

/** Memberships the test can change while sockets stay connected. */
class FakeAccess extends RealtimeAccess {
  families = new Map<string, Set<string>>();
  conversations = new Map<string, Set<string>>();
  checks = 0;

  async listFamilyIds(profileId: string) {
    return [...(this.families.get(profileId) ?? [])];
  }
  async canReadFamily(profileId: string, familyId: string) {
    this.checks++;
    return this.families.get(profileId)?.has(familyId) ?? false;
  }
  async canReadConversation(
    profileId: string,
    conversationId: string,
    familyId: string
  ) {
    this.checks++;
    return (
      familyId === FAMILY &&
      (this.conversations.get(profileId)?.has(conversationId) ?? false)
    );
  }
}

class FakeSocket implements HintSocket {
  frames: unknown[] = [];
  send(data: string) {
    this.frames.push(JSON.parse(data));
  }
  get hintTypes() {
    return this.frames.map((f) => (f as { data: { type: string } }).data.type);
  }
}

const momentHint = (familyId = FAMILY) => ({
  type: "moment.created" as const,
  familyId,
  momentId: MOMENT,
  occurredAt,
});
const messageHint = {
  type: "message.created" as const,
  familyId: FAMILY,
  conversationId: CONVERSATION,
  messageId: MESSAGE,
  occurredAt,
};

describe("RealtimeHub", () => {
  let access: FakeAccess;
  let hub: RealtimeHub;

  beforeEach(() => {
    access = new FakeAccess();
    hub = new RealtimeHub(access);
  });

  async function connect(profileId: string, familyIds: string[] = []) {
    access.families.set(profileId, new Set(familyIds));
    const socket = new FakeSocket();
    expect(await hub.connect(socket, profileId)).toBe(true);
    return socket;
  }

  it("sends a family hint, ids only, to the family's members", async () => {
    const member = await connect("alice", [FAMILY]);
    const outsider = await connect("mallory", [OTHER_FAMILY]);

    await hub.publishToFamily(momentHint());

    expect(member.frames).toEqual([
      {
        event: "hint",
        data: {
          v: 1,
          type: "moment.created",
          familyId: FAMILY,
          momentId: MOMENT,
          occurredAt: "2026-12-02T08:30:00.000Z",
        },
      },
    ]);
    expect(outsider.frames).toEqual([]);
  });

  it("stops a family's hints, and leaves its rooms, once the membership ends", async () => {
    const member = await connect("alice", [FAMILY]);
    access.conversations.set("alice", new Set([CONVERSATION]));
    await hub.publishToConversation(messageHint);
    expect(hub.roomsOf(member)).toEqual([
      `family:${FAMILY}`,
      "profile:alice",
      `conversation:${CONVERSATION}`,
    ]);

    access.families.set("alice", new Set());
    await hub.publishToFamily(momentHint());

    expect(member.hintTypes).toEqual(["message.created"]);
    expect(hub.roomsOf(member)).toEqual(["profile:alice"]);
  });

  it("sends a conversation hint only to profiles that may read it", async () => {
    const reader = await connect("alice", [FAMILY]);
    const familyButNotReader = await connect("bob", [FAMILY]);
    access.conversations.set("alice", new Set([CONVERSATION]));

    await hub.publishToConversation(messageHint);

    expect(reader.hintTypes).toEqual(["message.created"]);
    expect(familyButNotReader.frames).toEqual([]);
    expect(hub.roomsOf(familyButNotReader)).not.toContain(
      `conversation:${CONVERSATION}`
    );
  });

  it("stops a conversation's hints once the profile may no longer read it", async () => {
    const reader = await connect("alice", [FAMILY]);
    access.conversations.set("alice", new Set([CONVERSATION]));
    await hub.publishToConversation(messageHint);

    access.conversations.set("alice", new Set());
    await hub.publishToConversation(messageHint);

    expect(reader.hintTypes).toEqual(["message.created"]);
    expect(hub.roomsOf(reader)).not.toContain(`conversation:${CONVERSATION}`);
  });

  it("never sends a conversation hint to a socket outside the hint's family", async () => {
    // Even a misbehaving access check cannot widen the audience beyond the family room.
    const outsider = await connect("mallory", [OTHER_FAMILY]);
    access.conversations.set("mallory", new Set([CONVERSATION]));

    await hub.publishToConversation(messageHint);

    expect(outsider.frames).toEqual([]);
  });

  it("drops a conversation hint that names the wrong family", async () => {
    const reader = await connect("alice", [FAMILY]);
    access.conversations.set("alice", new Set([CONVERSATION]));
    await hub.publishToConversation(messageHint);

    await hub.publishToConversation({ ...messageHint, familyId: OTHER_FAMILY });

    expect(reader.hintTypes).toEqual(["message.created"]);
  });

  it("sends a notification hint to the recipient's sockets only", async () => {
    const recipient = await connect("alice", [FAMILY]);
    const otherDevice = await connect("alice", [FAMILY]);
    const familyMember = await connect("bob", [FAMILY]);

    await hub.publishToProfiles(["alice"], {
      type: "notification.created",
      notificationId: NOTIFICATION,
      occurredAt,
    });

    expect(recipient.hintTypes).toEqual(["notification.created"]);
    expect(otherDevice.hintTypes).toEqual(["notification.created"]);
    expect(familyMember.frames).toEqual([]);
  });

  it("sends a location hint only to named profiles still in that family", async () => {
    const recipient = await connect("alice", [FAMILY]);
    const formerMember = await connect("bob", [FAMILY]);
    access.families.set("bob", new Set());

    await hub.publishToProfiles(["alice", "bob"], {
      type: "location.updated",
      familyId: FAMILY,
      profileId: "3ebc6e71-ad85-4ebc-8d84-5c6f7a8b9ca3",
      occurredAt,
    });

    expect(recipient.hintTypes).toEqual(["location.updated"]);
    expect(formerMember.frames).toEqual([]);
  });

  it("delivers nothing after a socket disconnects", async () => {
    const socket = await connect("alice", [FAMILY]);
    hub.disconnect(socket);

    await hub.publishToFamily(momentHint());

    expect(socket.frames).toEqual([]);
    expect(hub.roomsOf(socket)).toEqual([]);
  });

  it("evicts only the target Family rooms and keeps the profile socket", async () => {
    const socket = await connect("alice", [FAMILY, OTHER_FAMILY]);
    access.conversations.set("alice", new Set([CONVERSATION]));
    await hub.publishToConversation(messageHint);

    access.families.set("alice", new Set([OTHER_FAMILY]));
    await hub.evictFromFamily("alice", FAMILY);

    expect(hub.roomsOf(socket)).toEqual([
      `family:${OTHER_FAMILY}`,
      "profile:alice",
    ]);
    await hub.publishToFamily(momentHint(FAMILY));
    await hub.publishToFamily(momentHint(OTHER_FAMILY));
    expect(socket.hintTypes).toEqual(["message.created", "moment.created"]);
  });

  it("ignores delayed eviction after a member rejoins and reconnects", async () => {
    const previous = await connect("alice", [FAMILY]);
    access.families.set("alice", new Set());
    hub.disconnect(previous);
    const rejoined = await connect("alice", [FAMILY]);
    access.conversations.set("alice", new Set([CONVERSATION]));
    await hub.publishToConversation(messageHint);

    await hub.evictFromFamily("alice", FAMILY);
    await hub.publishToFamily(momentHint());
    await hub.publishToConversation(messageHint);

    expect(rejoined.hintTypes).toEqual([
      "message.created",
      "moment.created",
      "message.created",
    ]);
    expect(hub.roomsOf(rejoined)).toContain(`conversation:${CONVERSATION}`);
    expect(hub.roomsOf(rejoined)).toContain(`family:${FAMILY}`);
  });

  it("keeps a reconnected socket when eviction's membership check is delayed", async () => {
    const previous = await connect("alice", [FAMILY]);
    access.families.set("alice", new Set());
    let answer!: (allowed: boolean) => void;
    access.canReadFamily = () =>
      new Promise<boolean>((resolve) => (answer = resolve));
    const eviction = hub.evictFromFamily("alice", FAMILY);
    hub.disconnect(previous);
    const rejoined = await connect("alice", [FAMILY]);

    answer(false);
    await eviction;

    expect(hub.roomsOf(rejoined)).toEqual([
      `family:${FAMILY}`,
      "profile:alice",
    ]);
  });

  it("keeps rooms and rejects eviction when the membership check fails", async () => {
    const socket = await connect("alice", [FAMILY]);
    access.canReadFamily = () => Promise.reject(new Error("db down"));

    await expect(hub.evictFromFamily("alice", FAMILY)).rejects.toThrow(
      "db down"
    );

    expect(hub.roomsOf(socket)).toEqual([`family:${FAMILY}`, "profile:alice"]);
  });

  it("reports a socket that disconnected while its rooms were loading", async () => {
    access.families.set("alice", new Set([FAMILY]));
    const socket = new FakeSocket();
    const connecting = hub.connect(socket, "alice");
    hub.disconnect(socket);

    expect(await connecting).toBe(false);
    await hub.publishToFamily(momentHint());
    expect(socket.frames).toEqual([]);
  });

  it("drops the hint, but keeps the rooms, when a membership check fails", async () => {
    const socket = await connect("alice", [FAMILY]);
    const canReadFamily = access.canReadFamily.bind(access);
    access.canReadFamily = () => Promise.reject(new Error("db down"));

    await expect(hub.publishToFamily(momentHint())).resolves.toBeUndefined();
    expect(socket.frames).toEqual([]);

    access.canReadFamily = canReadFamily;
    await hub.publishToFamily(momentHint());
    expect(socket.hintTypes).toEqual(["moment.created"]);
  });

  it("does not let a check that raced a revocation rejoin or deliver", async () => {
    const socket = await connect("alice", [FAMILY]);
    access.conversations.set("alice", new Set([CONVERSATION]));
    let answer!: (yes: boolean) => void;
    access.canReadConversation = () =>
      new Promise<boolean>((resolve) => (answer = resolve));
    const slow = hub.publishToConversation(messageHint);

    access.families.set("alice", new Set());
    await hub.publishToFamily(momentHint());
    answer(true);
    await slow;

    expect(socket.frames).toEqual([]);
    expect(hub.roomsOf(socket)).toEqual(["profile:alice"]);
  });

  it("drops a hint that carries a non-UUID id without throwing", async () => {
    const socket = await connect("alice", [FAMILY]);

    await expect(
      hub.publishToFamily({ ...momentHint(), momentId: "not-a-uuid" })
    ).resolves.toBeUndefined();
    expect(socket.frames).toEqual([]);
  });

  it("checks each profile once per hint, however many devices it has", async () => {
    await connect("alice", [FAMILY]);
    await connect("alice", [FAMILY]);
    access.checks = 0;

    await hub.publishToFamily(momentHint());

    expect(access.checks).toBe(1);
  });
});
