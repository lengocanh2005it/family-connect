/**
 * Chat wired to realtime hints (#28) and the inbox (#31): a real WebSocket
 * per member, real HTTP calls, real PostgreSQL.
 */
import WebSocket from "ws";
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  type TestApp,
  type TestUser,
} from "./support/index.js";

type Frame = { event: string; data?: Record<string, string> };

/** Lets frames already on the wire arrive before asserting none did. */
const settle = () => new Promise((resolve) => setTimeout(resolve, 150));

describe("Chat with realtime hints and notifications", () => {
  let api: TestApp;
  const sockets: WebSocket[] = [];

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterEach(() => {
    for (const ws of sockets.splice(0)) ws.close();
  });

  afterAll(async () => {
    await api?.close();
  });

  /** Opens a socket and resolves once the server says its rooms are ready. */
  async function connect(token: string) {
    const ws = new WebSocket(`${api.url.replace("http", "ws")}/v1/realtime`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    sockets.push(ws);
    // Every frame is kept, so hints may be awaited in any order.
    const frames: Frame[] = [];
    let arrived = () => {};
    ws.on("message", (raw) => {
      frames.push(JSON.parse(raw.toString()) as Frame);
      arrived();
    });
    const waitFor = async (match: (frame: Frame) => boolean) => {
      for (;;) {
        const found = frames.find(match);
        if (found) return found;
        await new Promise<void>((resolve) => (arrived = resolve));
      }
    };
    expect(await waitFor(() => true)).toEqual({ event: "ready" });
    /** The first hint of `type`, whatever arrived before it. */
    const nextHint = async (type: string) =>
      (await waitFor((frame) => frame.data?.type === type)).data;
    return { nextHint, hints: () => frames.filter((f) => f.event === "hint") };
  }

  async function call(
    token: string,
    method: string,
    path: string,
    body?: unknown
  ) {
    const response = await fetch(`${api.url}${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    expect(response.status).toBeLessThan(300);
    return response.json() as Promise<Record<string, unknown>>;
  }

  const send = (
    token: string,
    conversationId: string,
    clientMessageId: string = crypto.randomUUID()
  ) =>
    call(token, "POST", `/v1/conversations/${conversationId}/messages`, {
      clientMessageId,
      body: "Dinner at 7?",
    });

  type Inbox = { items: Record<string, unknown>[] };
  const inbox = async (token: string) =>
    ((await call(token, "GET", "/v1/notifications")) as unknown as Inbox).items;

  async function arrange() {
    const anh = await createUser(api.prisma, { displayName: "Anh" });
    const bao = await createUser(api.prisma, { displayName: "Bảo" });
    const outsider = await createUser(api.prisma, { displayName: "Outsider" });
    const family = await createFamily(api.prisma, {
      owner: anh,
      members: [bao],
    });
    await createFamily(api.prisma, { owner: outsider });
    const token = async (user: TestUser) => loginAs(api.url, user);
    return {
      family,
      bao,
      anhToken: await token(anh),
      baoToken: await token(bao),
      outsiderToken: await token(outsider),
    };
  }

  it("hints a group message to the members' sockets, never an outsider's", async () => {
    const { family, anhToken, baoToken, outsiderToken } = await arrange();
    // Connected while the group is created: must not be added to its room.
    const outsiderSocket = await connect(outsiderToken);
    const group = await call(
      anhToken,
      "GET",
      `/v1/families/${family.id}/conversations/group`
    );
    // Connected after: joins the group room on connect.
    const baoSocket = await connect(baoToken);

    const message = await send(anhToken, group.id as string);

    expect(await baoSocket.nextHint("message.created")).toEqual({
      v: 1,
      type: "message.created",
      familyId: family.id,
      conversationId: group.id,
      messageId: message.id,
      occurredAt: message.createdAt,
    });
    const [row] = await inbox(baoToken);
    expect(await baoSocket.nextHint("notification.created")).toEqual({
      v: 1,
      type: "notification.created",
      notificationId: row.id,
      occurredAt: expect.any(String),
    });
    await settle();
    expect(outsiderSocket.hints()).toEqual([]);
  });

  it("collapses group messages into one row until the chat is opened", async () => {
    const { family, anhToken, baoToken } = await arrange();
    const group = await call(
      anhToken,
      "GET",
      `/v1/families/${family.id}/conversations/group`
    );
    const conversationId = group.id as string;
    const retried = crypto.randomUUID();
    await send(anhToken, conversationId, retried);
    await send(anhToken, conversationId);
    await send(anhToken, conversationId, retried); // replay: stores nothing

    expect(await inbox(baoToken)).toEqual([
      expect.objectContaining({
        type: "GROUP_MESSAGES",
        entityId: conversationId,
        count: 2,
        readAt: null,
      }),
    ]);

    await call(baoToken, "GET", `/v1/conversations/${conversationId}/messages`);
    await send(anhToken, conversationId);

    const [latest, opened] = await inbox(baoToken);
    expect(latest).toMatchObject({ count: 1, readAt: null });
    expect(opened).toMatchObject({ count: 2, readAt: expect.any(String) });
  });

  it("hints and notifies a direct message to the other participant only", async () => {
    const { family, bao, anhToken, baoToken } = await arrange();
    const anhSocket = await connect(anhToken);
    const baoSocket = await connect(baoToken);
    // Opened after both connected: the sockets join the new room at once.
    const dm = await call(
      anhToken,
      "POST",
      `/v1/families/${family.id}/conversations/direct`,
      { userId: bao.id }
    );

    const message = await send(anhToken, dm.id as string);

    expect(await baoSocket.nextHint("message.created")).toMatchObject({
      conversationId: dm.id,
      messageId: message.id,
    });
    expect(await anhSocket.nextHint("message.created")).toMatchObject({
      messageId: message.id,
    });
    expect(await inbox(baoToken)).toEqual([
      expect.objectContaining({
        type: "DM_RECEIVED",
        entityType: "MESSAGE",
        entityId: message.id,
        parentId: dm.id,
        count: 1,
      }),
    ]);
    expect(await inbox(anhToken)).toEqual([]);
  });
});
