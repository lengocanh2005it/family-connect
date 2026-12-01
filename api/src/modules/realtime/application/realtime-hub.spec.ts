import { ConnectSocketUseCase } from "./connect-socket.use-case.js";
import type {
  MessageCreatedHint,
  MomentCreatedHint,
  NotificationCreatedHint,
} from "./hint.js";
import {
  ActiveFamilyMemberships,
  ConversationMemberships,
} from "./realtime-memberships.js";
import { RealtimeHub, type HintSocket } from "./realtime-hub.js";

const ANA = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const BEN = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
const FAMILY = "f1f1f1f1-f1f1-4f1f-8f1f-f1f1f1f1f1f1";
const OTHER_FAMILY = "f2f2f2f2-f2f2-4f2f-8f2f-f2f2f2f2f2f2";
const CONVERSATION = "c1c1c1c1-c1c1-4c1c-8c1c-c1c1c1c1c1c1";
const ID = "11111111-1111-4111-8111-111111111111";
const at = new Date("2026-12-02T08:30:00.000Z");

const moment = (familyId: string): MomentCreatedHint => ({
  type: "moment.created",
  familyId,
  momentId: ID,
  occurredAt: at,
});
const notification: NotificationCreatedHint = {
  type: "notification.created",
  notificationId: ID,
  occurredAt: at,
};

class FakeSocket implements HintSocket {
  readonly frames: unknown[] = [];
  closedWith?: [number, string];
  send(data: string) {
    this.frames.push(JSON.parse(data));
  }
  close(code: number, reason: string) {
    this.closedWith = [code, reason];
  }
  hints() {
    return this.frames.filter((f) => (f as { event: string }).event === "hint");
  }
  hintData(field: string) {
    return this.hints().map(
      (f) => (f as { data: Record<string, string> }).data[field]
    );
  }
}

class FakeFamilies extends ActiveFamilyMemberships {
  constructor(
    readonly byProfile: Record<string, string[]>,
    readonly gate: Promise<void> = Promise.resolve()
  ) {
    super();
  }
  async listActiveFamilyIds(profileId: string) {
    await this.gate;
    return this.byProfile[profileId] ?? [];
  }
}

class FakeConversations extends ConversationMemberships {
  async listActiveConversations(profileId: string) {
    return profileId === ANA
      ? [{ conversationId: CONVERSATION, familyId: FAMILY }]
      : [];
  }
}

const message = (conversationId: string): MessageCreatedHint => ({
  type: "message.created",
  familyId: FAMILY,
  conversationId,
  messageId: ID,
  occurredAt: at,
});

function setup(
  families = new FakeFamilies({ [ANA]: [FAMILY], [BEN]: [OTHER_FAMILY] })
) {
  const hub = new RealtimeHub();
  const connect = new ConnectSocketUseCase(
    hub,
    families,
    new FakeConversations()
  );
  return { hub, connect };
}

describe("RealtimeHub", () => {
  it("delivers a family hint to that family's members only", async () => {
    const { hub, connect } = setup();
    const ana = new FakeSocket();
    const ben = new FakeSocket();
    await connect.execute(ana, ANA, "ana-phone");
    await connect.execute(ben, BEN, "ben-phone");

    hub.publishToFamily(FAMILY, moment(FAMILY));

    expect(ana.hints()).toEqual([
      {
        event: "hint",
        data: {
          v: 1,
          type: "moment.created",
          familyId: FAMILY,
          momentId: ID,
          occurredAt: at.toISOString(),
        },
      },
    ]);
    expect(ben.hints()).toEqual([]);
  });

  it("sends ready once the socket is in its rooms", async () => {
    const { connect } = setup();
    const ana = new FakeSocket();
    await connect.execute(ana, ANA, "ana-phone");
    expect(ana.frames).toEqual([{ event: "ready" }]);
  });

  it("delivers conversation and profile hints to their rooms", async () => {
    const { hub, connect } = setup();
    const ana = new FakeSocket();
    const ben = new FakeSocket();
    await connect.execute(ana, ANA, "ana-phone");
    await connect.execute(ben, BEN, "ben-phone");

    hub.publishToConversation(CONVERSATION, message(CONVERSATION));
    hub.publishToProfiles([BEN], notification);

    expect(ana.hintData("type")).toEqual(["message.created"]);
    expect(ben.hintData("type")).toEqual(["notification.created"]);
  });

  it("evicts every socket of that profile from that family only", async () => {
    const { hub, connect } = setup(
      new FakeFamilies({ [ANA]: [FAMILY, OTHER_FAMILY], [BEN]: [FAMILY] })
    );
    const phone = new FakeSocket();
    const tablet = new FakeSocket();
    const ben = new FakeSocket();
    await connect.execute(phone, ANA, "ana-phone");
    await connect.execute(tablet, ANA, "ana-tablet");
    await connect.execute(ben, BEN, "ben-phone");

    hub.evictFromFamily(ANA, FAMILY);
    hub.publishToFamily(FAMILY, moment(FAMILY));
    hub.publishToFamily(OTHER_FAMILY, moment(OTHER_FAMILY));

    for (const socket of [phone, tablet]) {
      expect(socket.hintData("familyId")).toEqual([OTHER_FAMILY]);
    }
    expect(ben.hints()).toHaveLength(1);
  });

  it("does not let a socket join a family it was evicted from while its rooms were loading", async () => {
    let release!: () => void;
    const gate = new Promise<void>((resolve) => (release = resolve));
    const { hub, connect } = setup(new FakeFamilies({ [ANA]: [FAMILY] }, gate));
    const ana = new FakeSocket();

    const connecting = connect.execute(ana, ANA, "ana-phone");
    hub.evictFromFamily(ANA, FAMILY);
    release();
    await connecting;
    hub.publishToFamily(FAMILY, moment(FAMILY));

    expect(ana.hints()).toEqual([]);
  });

  it("stops delivering to a disconnected socket, even one still loading", async () => {
    let release!: () => void;
    const gate = new Promise<void>((resolve) => (release = resolve));
    const { hub, connect } = setup(new FakeFamilies({ [ANA]: [FAMILY] }, gate));
    const loading = new FakeSocket();
    const connecting = connect.execute(loading, ANA, "ana-phone");
    hub.disconnect(loading);
    release();
    await connecting;

    hub.publishToFamily(FAMILY, moment(FAMILY));
    hub.publishToProfiles([ANA], notification);

    expect(loading.frames).toEqual([]);
  });

  it("closes and forgets only the sockets of an ended Auth Session", async () => {
    const { hub, connect } = setup();
    const phone = new FakeSocket();
    const tablet = new FakeSocket();
    await connect.execute(phone, ANA, "ana-phone");
    await connect.execute(tablet, ANA, "ana-tablet");

    hub.disconnectSession("ana-phone");
    hub.publishToFamily(FAMILY, moment(FAMILY));

    expect(phone.closedWith).toEqual([4001, "Session ended"]);
    expect(phone.hints()).toEqual([]);
    expect(tablet.closedWith).toBeUndefined();
    expect(tablet.hints()).toHaveLength(1);
  });

  it("takes an evicted profile out of that family's conversation rooms too", async () => {
    const { hub, connect } = setup();
    const ana = new FakeSocket();
    await connect.execute(ana, ANA, "ana-phone");

    hub.evictFromFamily(ANA, FAMILY);
    hub.publishToConversation(CONVERSATION, message(CONVERSATION));

    expect(ana.hints()).toEqual([]);
  });

  it("does not join a conversation of a family evicted while rooms were loading", async () => {
    let release!: () => void;
    const gate = new Promise<void>((resolve) => (release = resolve));
    const { hub, connect } = setup(new FakeFamilies({ [ANA]: [FAMILY] }, gate));
    const ana = new FakeSocket();

    const connecting = connect.execute(ana, ANA, "ana-phone");
    hub.evictFromFamily(ANA, FAMILY);
    release();
    await connecting;
    hub.publishToConversation(CONVERSATION, message(CONVERSATION));

    expect(ana.hints()).toEqual([]);
  });

  it("adds connected family members to a conversation created after they connected", async () => {
    const { hub, connect } = setup(
      new FakeFamilies({ [ANA]: [FAMILY], [BEN]: [FAMILY] })
    );
    const ana = new FakeSocket();
    const ben = new FakeSocket();
    await connect.execute(ana, ANA, "ana-phone");
    await connect.execute(ben, BEN, "ben-phone");
    const group = "c2c2c2c2-c2c2-4c2c-8c2c-c2c2c2c2c2c2";
    const direct = "c3c3c3c3-c3c3-4c3c-8c3c-c3c3c3c3c3c3";

    hub.joinConversation(group, FAMILY);
    hub.joinConversation(direct, FAMILY, [BEN]);
    hub.publishToConversation(group, message(group));
    hub.publishToConversation(direct, message(direct));

    expect(ana.hintData("conversationId")).toEqual([group]);
    expect(ben.hintData("conversationId")).toEqual([group, direct]);
  });

  it("does not add a socket evicted from the family to its new conversation", async () => {
    const { hub, connect } = setup();
    const ana = new FakeSocket();
    await connect.execute(ana, ANA, "ana-phone");
    hub.evictFromFamily(ANA, FAMILY);
    const group = "c2c2c2c2-c2c2-4c2c-8c2c-c2c2c2c2c2c2";

    hub.joinConversation(group, FAMILY);
    hub.publishToConversation(group, message(group));

    expect(ana.hints()).toEqual([]);
  });
});
