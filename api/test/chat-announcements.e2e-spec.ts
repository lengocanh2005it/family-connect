import { HintPublisher } from "../src/modules/realtime/application/hint-publisher.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
  type TestUser,
} from "./support/index.js";
import { HintClient } from "./support/hint-client.js";

type InboxItem = {
  id: string;
  type: string;
  entityId: string;
  parentId?: string;
  actorId?: string;
  count: number;
  readAt?: string | null;
};

describe("A sent message reaches the inbox and the sockets (F19, #28)", () => {
  let api: TestApp;
  const sockets: HintClient[] = [];

  beforeAll(async () => {
    api = await startTestApp({
      env: { FAMILY_CLEANUP_WORKER: "off", RATE_LIMIT_LOGIN_IP: "1000/300" },
    });
  });

  afterEach(() => {
    for (const socket of sockets.splice(0)) socket.close();
  });

  afterAll(() => api?.close());

  const call = (token: string, path: string, body?: unknown) =>
    fetch(`${api.url}/v1${path}`, {
      method: body === undefined ? "GET" : "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  /** A user; `signIn` fills in the token and opens the socket. */
  async function person(displayName: string) {
    const user = await createUser(api.prisma, { displayName });
    return { user, token: "", socket: undefined as unknown as HintClient };
  }
  type Person = Awaited<ReturnType<typeof person>>;

  async function signIn(p: Person) {
    p.token = await loginAs(api.url, p.user);
    p.socket = await HintClient.open(
      api.url.replace(/^http/, "ws") + "/v1/realtime",
      p.token
    );
    sockets.push(p.socket);
  }

  /** Alice, Bob and Carol share a family with a group chat; Mallory owns another. */
  async function family() {
    const [alice, bob, carol, mallory] = await Promise.all(
      ["Alice", "Bob", "Carol", "Mallory"].map(person)
    );
    const users = (...people: Person[]): TestUser[] =>
      people.map((p) => p.user);
    const home = await createFamily(api.prisma, {
      owner: alice!.user,
      members: users(bob!, carol!),
    });
    await createFamily(api.prisma, { owner: mallory!.user });
    await Promise.all([alice!, bob!, carol!, mallory!].map(signIn));
    const group = (await (
      await call(alice!.token, `/families/${home.id}/conversations/group`)
    ).json()) as { id: string };
    return {
      alice: alice!,
      bob: bob!,
      carol: carol!,
      mallory: mallory!,
      home,
      groupId: group.id,
    };
  }

  const text = (clientMessageId = crypto.randomUUID()) => ({
    clientMessageId,
    type: "TEXT",
    body: "Dinner at seven",
  });

  async function send(from: Person, conversationId: string, body: unknown) {
    const response = await call(
      from.token,
      `/conversations/${conversationId}/messages`,
      body
    );
    expect(response.status).toBe(201);
    return (await response.json()) as { id: string };
  }

  async function openDm(from: Person, to: Person, familyId: string) {
    const response = await call(
      from.token,
      `/families/${familyId}/conversations/direct`,
      { userId: to.user.id }
    );
    return ((await response.json()) as { id: string }).id;
  }

  async function inbox(p: Person): Promise<InboxItem[]> {
    const response = await call(p.token, "/notifications");
    expect(response.status).toBe(200);
    return ((await response.json()) as { items: InboxItem[] }).items;
  }

  /** Every row written for the user, also those the inbox would hide. */
  const storedFor = (p: Person) =>
    api.prisma.notification.count({ where: { recipient_id: p.user.id } });

  /**
   * The hints the socket has received. A marker hint is sent last and awaited:
   * frames on one socket arrive in order, so nothing earlier is still on its way.
   */
  async function hintsOf(p: Person) {
    const marker = crypto.randomUUID();
    await api.app.get(HintPublisher).publishToProfiles([p.user.id], {
      type: "notification.created",
      notificationId: marker,
      occurredAt: new Date(),
    });
    await p.socket.next((frame) => frame.data?.notificationId === marker);
    return p.socket.hints().filter((hint) => hint.notificationId !== marker);
  }

  const leave = async (p: Person, familyId: string) =>
    expect(
      (
        await call(p.token, `/families/${familyId}/leave`, {
          requestId: crypto.randomUUID(),
        })
      ).status
    ).toBeLessThan(300);

  it("collapses group messages into one inbox row for each other member, never the sender or another family", async () => {
    const { alice, bob, carol, mallory, home, groupId } = await family();
    await send(alice, groupId, text());
    const second = await send(alice, groupId, text());

    for (const recipient of [bob, carol]) {
      const rows = await inbox(recipient);
      expect(rows).toEqual([
        expect.objectContaining({
          type: "GROUP_MESSAGES",
          entityId: groupId,
          actorId: alice.user.id,
          count: 2,
        }),
      ]);
      const hints = await hintsOf(recipient);
      expect(hints.filter((h) => h.type === "message.created")).toHaveLength(2);
      expect(hints.at(-2)).toEqual({
        v: 1,
        type: "message.created",
        familyId: home.id,
        conversationId: groupId,
        messageId: second.id,
        occurredAt: expect.any(String),
      });
      // The row changed in place, so both hints name it.
      expect(
        hints
          .filter((h) => h.type === "notification.created")
          .map((h) => h.notificationId)
      ).toEqual([rows[0]!.id, rows[0]!.id]);
    }

    expect(await storedFor(alice)).toBe(0);
    // The sender's other devices refetch the chat, not the inbox.
    expect((await hintsOf(alice)).map((h) => h.type)).toEqual([
      "message.created",
      "message.created",
    ]);
    expect(await storedFor(mallory)).toBe(0);
    expect(await inbox(mallory)).toEqual([]);
    expect(await hintsOf(mallory)).toEqual([]);
  });

  it("notifies only the other member of a DM about a location snapshot", async () => {
    const { alice, bob, carol, home } = await family();
    const dmId = await openDm(alice, bob, home.id);
    const message = await send(alice, dmId, {
      clientMessageId: crypto.randomUUID(),
      type: "LOCATION",
      location: {
        lat: 10.5,
        lon: 106.5,
        accuracy: 12,
        capturedAt: new Date().toISOString(),
      },
    });

    const rows = await inbox(bob);
    expect(rows).toEqual([
      expect.objectContaining({
        type: "DM_RECEIVED",
        entityId: message.id,
        parentId: dmId,
        actorId: alice.user.id,
        count: 1,
      }),
    ]);
    expect((await hintsOf(bob)).map((h) => h.type)).toEqual([
      "message.created",
      "notification.created",
    ]);
    // Carol is in the family but not in the DM.
    expect(await storedFor(carol)).toBe(0);
    expect(await hintsOf(carol)).toEqual([]);
    expect(await storedFor(alice)).toBe(0);
  });

  it("adds no notification and no hint when a send is replayed", async () => {
    const { alice, bob, groupId } = await family();
    const body = text();
    const first = await send(alice, groupId, body);
    expect((await send(alice, groupId, body)).id).toBe(first.id);

    expect((await inbox(bob))[0]).toMatchObject({ count: 1 });
    expect((await hintsOf(bob)).map((h) => h.type)).toEqual([
      "message.created",
      "notification.created",
    ]);
  });

  it("gives a member who left the family no notification and no hint", async () => {
    const { alice, bob, carol, home, groupId } = await family();
    await leave(carol, home.id);
    await send(alice, groupId, text());

    expect(await inbox(bob)).toHaveLength(1);
    expect(await storedFor(carol)).toBe(0);
    expect(await hintsOf(carol)).toEqual([]);
  });

  it("refuses a send to an archived DM and notifies nobody", async () => {
    const { alice, bob, home } = await family();
    const dmId = await openDm(alice, bob, home.id);
    await leave(bob, home.id);

    await expectOutsider404(
      await call(alice.token, `/conversations/${dmId}/messages`, text())
    );
    expect(await api.prisma.notification.count()).toBe(0);
    expect(await hintsOf(bob)).toEqual([]);
    expect(await hintsOf(alice)).toEqual([]);
  });

  const markRead = (p: Person, conversationId: string) =>
    call(p.token, `/conversations/${conversationId}/read`, {});

  it("marks the group row read when the chat is opened, so the next message starts a new row", async () => {
    const { alice, bob, carol, groupId } = await family();
    await send(alice, groupId, text());
    await send(alice, groupId, text());

    expect((await markRead(bob, groupId)).status).toBe(204);
    // Reading again changes nothing.
    expect((await markRead(bob, groupId)).status).toBe(204);
    await send(alice, groupId, text());

    expect(await inbox(bob)).toEqual([
      expect.objectContaining({ count: 1, readAt: null }),
      expect.objectContaining({ count: 2, readAt: expect.any(String) }),
    ]);
    // Bob read his own row only.
    expect(await inbox(carol)).toEqual([
      expect.objectContaining({ count: 3, readAt: null }),
    ]);
  });

  it("marks the DM rows read when the DM is opened", async () => {
    const { alice, bob, home } = await family();
    const dmId = await openDm(alice, bob, home.id);
    await send(alice, dmId, text());
    await send(alice, dmId, text());

    expect((await markRead(bob, dmId)).status).toBe(204);

    const unread = await call(bob.token, "/notifications/unread-count");
    expect(await unread.json()).toEqual({ count: 0 });
  });

  it("lets the member who stayed mark an archived DM read", async () => {
    const { alice, bob, home } = await family();
    const dmId = await openDm(alice, bob, home.id);
    await send(bob, dmId, text());
    await leave(bob, home.id);

    expect((await markRead(alice, dmId)).status).toBe(204);

    const unread = await call(alice.token, "/notifications/unread-count");
    expect(await unread.json()).toEqual({ count: 0 });
  });

  it("hides the read route from another family, a family member outside the DM and a member who left", async () => {
    const { alice, bob, carol, mallory, home, groupId } = await family();
    const dmId = await openDm(alice, bob, home.id);
    await send(alice, groupId, text());
    await send(alice, dmId, text());

    await expectOutsider404(await markRead(mallory, groupId));
    await expectOutsider404(await markRead(mallory, dmId));
    await expectOutsider404(await markRead(carol, dmId));
    await leave(bob, home.id);
    await expectOutsider404(await markRead(bob, groupId));
    await expectOutsider404(await markRead(bob, dmId));

    expect(
      await api.prisma.notification.count({ where: { read_at: null } })
    ).toBe(3);
    expect(
      await api.prisma.notification.count({ where: { read_at: { not: null } } })
    ).toBe(0);
  });

  it("refuses an outsider's send and notifies nobody", async () => {
    const { alice, bob, mallory, groupId } = await family();

    await expectOutsider404(
      await call(mallory.token, `/conversations/${groupId}/messages`, text())
    );
    expect(await api.prisma.notification.count()).toBe(0);
    for (const member of [alice, bob])
      expect(await hintsOf(member)).toEqual([]);
  });
});
