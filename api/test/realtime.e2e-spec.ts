import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { WsAdapter } from "@nestjs/platform-ws";
import { Test } from "@nestjs/testing";
import WebSocket from "ws";
import { AppModule } from "../src/app.module.js";
import { FamilyCleanupWorker } from "../src/modules/family/infrastructure/family-cleanup.worker.js";
import { HintPublisher } from "../src/modules/realtime/application/hint-publisher.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  type TestApp,
  type TestFamily,
  type TestUser,
} from "./support/index.js";
import { HintClient } from "./support/hint-client.js";
import { handshakeStatus } from "./ws-handshake.js";

const occurredAt = new Date("2026-12-02T08:30:00.000Z");

describe("WebSocket /v1/realtime", () => {
  let t: TestApp;
  let wsUrl: string;
  let hints: HintPublisher;
  let alice: TestUser;
  let mallory: TestUser;
  let family: TestFamily;
  let otherFamily: TestFamily;
  const open: HintClient[] = [];

  beforeAll(async () => {
    // The suite shares one app and logs in more than the default 20 times per
    // IP; keep the login limit out of the way, as location-sharing does.
    t = await startTestApp({
      env: { FAMILY_CLEANUP_WORKER: "off", RATE_LIMIT_LOGIN_IP: "1000/300" },
    });
    wsUrl = t.url.replace(/^http/, "ws") + "/v1/realtime";
    hints = t.app.get(HintPublisher);
  });

  // The e2e harness empties the database before each test, so seed per test.
  beforeEach(async () => {
    alice = await createUser(t.prisma);
    mallory = await createUser(t.prisma);
    family = await createFamily(t.prisma, { owner: alice });
    otherFamily = await createFamily(t.prisma, { owner: mallory });
  });

  afterEach(() => {
    for (const client of open.splice(0)) client.close();
  });

  afterAll(() => t?.close());

  async function connect(user: TestUser) {
    const client = await HintClient.open(wsUrl, await loginAs(t.url, user));
    open.push(client);
    return client;
  }

  const postJson = (path: string, body: unknown) =>
    fetch(`${t.url}${path}`, {
      method: "POST",
      headers: { ...clientHeaders, "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });

  /** Like `loginAs`, but keeps the refresh token so the session can be ended. */
  async function logIn(user: TestUser) {
    const { email, password } = user;
    const response = await postJson("/v1/auth/login", { email, password });
    return (await response.json()) as {
      accessToken: string;
      refreshToken: string;
    };
  }

  async function logOut(refreshToken: string) {
    const response = await postJson("/v1/auth/logout", { refreshToken });
    expect(response.status).toBe(204);
  }

  const momentHint = (familyId: string) => ({
    type: "moment.created" as const,
    familyId,
    momentId: crypto.randomUUID(),
    occurredAt,
  });

  /**
   * Sends a notification hint to the user's own sockets and waits for it. Frames
   * on one socket arrive in order, so anything published before this marker that
   * was going to arrive has arrived.
   */
  async function flush(user: TestUser, client: HintClient) {
    const notificationId = crypto.randomUUID();
    await hints.publishToProfiles([user.id], {
      type: "notification.created",
      notificationId,
      occurredAt,
    });
    await client.next((f) => f.data?.notificationId === notificationId);
  }

  async function groupConversationId(user: TestUser, familyId: string) {
    const res = await fetch(
      `${t.url}/v1/families/${familyId}/conversations/group`,
      {
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${await loginAs(t.url, user)}`,
        },
      }
    );
    expect(res.status).toBe(200);
    return ((await res.json()) as { id: string }).id;
  }

  /**
   * Adds a second member to the family and connects them. Resolves once their
   * socket has received a first group-chat hint, so it is in both rooms.
   */
  async function connectedMember() {
    const bob = await createUser(t.prisma);
    await t.prisma.familyMember.create({
      data: { family_id: family.id, user_id: bob.id, role: "MEMBER" },
    });
    const conversationId = await groupConversationId(bob, family.id);
    const client = await connect(bob);
    const message = () => ({
      type: "message.created" as const,
      familyId: family.id,
      conversationId,
      messageId: crypto.randomUUID(),
      occurredAt,
    });
    await hints.publishToConversation(message());
    await client.next((f) => f.data?.type === "message.created");
    return { bob, client, message };
  }

  it("sends ready once the socket is in its rooms", async () => {
    const client = await connect(alice);
    expect(client.frames).toEqual([{ event: "ready" }]);
  });

  it("sends a family hint with ids only to the family, not to another family", async () => {
    const member = await connect(alice);
    const outsider = await connect(mallory);
    const hint = momentHint(family.id);
    // A careless caller passes content along; only the ids may reach the wire.
    const careless = { ...hint, caption: "Beach day", lat: 10.762622 };

    await hints.publishToFamily(careless);
    await flush(mallory, outsider);

    expect(await member.next((f) => f.event === "hint")).toEqual({
      event: "hint",
      data: {
        v: 1,
        type: "moment.created",
        familyId: family.id,
        momentId: hint.momentId,
        occurredAt: "2026-12-02T08:30:00.000Z",
      },
    });
    expect(outsider.hints().map((h) => h.type)).toEqual([
      "notification.created",
    ]);
  });

  it("sends a conversation hint to its members, not to another family", async () => {
    const conversationId = await groupConversationId(alice, family.id);
    const member = await connect(alice);
    const outsider = await connect(mallory);
    const messageId = crypto.randomUUID();

    await hints.publishToConversation({
      type: "message.created",
      familyId: family.id,
      conversationId,
      messageId,
      occurredAt,
    });
    // Claiming the outsider's family does not reach the outsider either.
    await hints.publishToConversation({
      type: "message.created",
      familyId: otherFamily.id,
      conversationId,
      messageId,
      occurredAt,
    });
    await flush(mallory, outsider);
    await flush(alice, member);

    expect(member.hints().map((h) => h.messageId)).toEqual([
      messageId,
      undefined,
    ]);
    expect(outsider.hints().map((h) => h.type)).toEqual([
      "notification.created",
    ]);
  });

  it("sends a DM hint to its two members, not to a third member of the family", async () => {
    const bob = await createUser(t.prisma);
    const carol = await createUser(t.prisma);
    for (const user of [bob, carol]) {
      await t.prisma.familyMember.create({
        data: { family_id: family.id, user_id: user.id, role: "MEMBER" },
      });
    }
    const opened = await fetch(
      `${t.url}/v1/families/${family.id}/conversations/direct`,
      {
        method: "POST",
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${await loginAs(t.url, alice)}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ userId: bob.id }),
      }
    );
    expect(opened.status).toBe(200);
    const { id: conversationId } = (await opened.json()) as { id: string };
    const peer = await connect(bob);
    const third = await connect(carol);
    const messageId = crypto.randomUUID();

    await hints.publishToConversation({
      type: "message.created",
      familyId: family.id,
      conversationId,
      messageId,
      occurredAt,
    });
    await flush(carol, third);

    expect(await peer.next((f) => f.event === "hint")).toMatchObject({
      data: { conversationId, messageId },
    });
    expect(third.hints().map((h) => h.type)).toEqual(["notification.created"]);
  });

  it("stops family and conversation hints once the membership is inactive", async () => {
    const { bob, client, message } = await connectedMember();

    await t.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: family.id, user_id: bob.id } },
      data: { status: "INACTIVE" },
    });
    await hints.publishToFamily(momentHint(family.id));
    await hints.publishToConversation(message());
    await flush(bob, client);

    expect(client.hints().map((h) => h.type)).toEqual([
      "message.created",
      "notification.created",
    ]);
  });

  it("stops hints on an open socket once the Owner removes the member, before any eviction task runs", async () => {
    const { bob, client, message } = await connectedMember();

    const removed = await fetch(
      `${t.url}/v1/families/${family.id}/members/${bob.id}`,
      {
        method: "DELETE",
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${await loginAs(t.url, alice)}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ requestId: crypto.randomUUID() }),
      }
    );
    expect(removed.status).toBe(204);
    // The cleanup worker is off: only the per-delivery membership check stands
    // between the removed member's still-open socket and these hints.
    await hints.publishToFamily(momentHint(family.id));
    await hints.publishToConversation(message());
    await hints.publishToProfiles([bob.id], {
      type: "location.updated",
      familyId: family.id,
      profileId: alice.id,
      occurredAt,
    });
    await flush(bob, client);

    expect(client.hints().map((h) => h.type)).toEqual([
      "message.created",
      "notification.created",
    ]);
  });

  it("evicts the removed member's open socket from family rooms when the cleanup worker runs", async () => {
    const { bob, client, message } = await connectedMember();
    const bobHeaders = {
      ...clientHeaders,
      Authorization: `Bearer ${await loginAs(t.url, bob)}`,
      "Content-Type": "application/json",
    };

    const removed = await fetch(
      `${t.url}/v1/families/${family.id}/members/${bob.id}`,
      {
        method: "DELETE",
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${await loginAs(t.url, alice)}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ requestId: crypto.randomUUID() }),
      }
    );
    expect(removed.status).toBe(204);

    // The worker is off in this suite: run the REALTIME_EVICT task by hand.
    await expect(
      t.app.get(FamilyCleanupWorker).processDue()
    ).resolves.toBeGreaterThanOrEqual(1);

    // Rejoin on the same socket, without reconnecting. Rooms load only at
    // connect, so an evicted socket stays out of the family rooms even though
    // the membership is active again; the per-delivery check alone would let
    // these hints through, which is what makes this test able to fail.
    const invite = await fetch(`${t.url}/v1/families/${family.id}/invites`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await loginAs(t.url, alice)}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({}),
    });
    expect(invite.status).toBe(201);
    const { token } = (await invite.json()) as { token: string };
    const joined = await fetch(`${t.url}/v1/invites/claim`, {
      method: "POST",
      headers: bobHeaders,
      body: JSON.stringify({ token }),
    });
    expect(joined.status).toBe(201);

    await hints.publishToFamily(momentHint(family.id));
    await hints.publishToConversation(message());
    await flush(bob, client);

    // The socket itself stays open with its profile room; only the family
    // and conversation rooms were evicted.
    expect(client.ws.readyState).toBe(WebSocket.OPEN);
    expect(client.hints().map((h) => h.type)).toEqual([
      "message.created",
      "notification.created",
    ]);

    // Positive control: a fresh socket loads the rejoined rooms at connect.
    const reconnected = await connect(bob);
    await hints.publishToFamily(momentHint(family.id));
    await flush(bob, reconnected);
    expect(reconnected.hints().map((h) => h.type)).toEqual([
      "moment.created",
      "notification.created",
    ]);
  });

  it("ignores anything the client sends", async () => {
    const client = await connect(alice);
    client.ws.send(JSON.stringify({ event: "join", data: otherFamily.id }));
    client.ws.send("not json");

    await flush(alice, client);

    expect(client.ws.readyState).toBe(WebSocket.OPEN);
    expect(client.frames.map((f) => f.event)).toEqual(["ready", "hint"]);
  });

  it("keeps family and conversation hints after rejoin when an old eviction task runs", async () => {
    const bob = await createUser(t.prisma);
    await t.prisma.familyMember.create({
      data: { family_id: family.id, user_id: bob.id, role: "MEMBER" },
    });
    const conversationId = await groupConversationId(bob, family.id);
    const previous = await connect(bob);
    const memberHeaders = {
      ...clientHeaders,
      Authorization: `Bearer ${await loginAs(t.url, bob)}`,
      "Content-Type": "application/json",
    };
    const left = await fetch(`${t.url}/v1/families/${family.id}/leave`, {
      method: "POST",
      headers: memberHeaders,
      body: JSON.stringify({ requestId: crypto.randomUUID() }),
    });
    expect(left.status).toBe(204);
    previous.close();

    const invite = await fetch(`${t.url}/v1/families/${family.id}/invites`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await loginAs(t.url, alice)}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({}),
    });
    expect(invite.status).toBe(201);
    const { token } = (await invite.json()) as { token: string };
    const joined = await fetch(`${t.url}/v1/invites/claim`, {
      method: "POST",
      headers: memberHeaders,
      body: JSON.stringify({ token }),
    });
    expect(joined.status).toBe(201);
    const rejoined = await connect(bob);

    await expect(t.app.get(FamilyCleanupWorker).processDue()).resolves.toBe(1);
    expect(
      await t.prisma.familyCleanupTask.count({
        where: {
          family_id: family.id,
          user_id: bob.id,
          kind: "REALTIME_EVICT",
          completed_at: { not: null },
        },
      })
    ).toBe(1);
    await hints.publishToFamily(momentHint(family.id));
    await hints.publishToConversation({
      type: "message.created",
      familyId: family.id,
      conversationId,
      messageId: crypto.randomUUID(),
      occurredAt,
    });
    await flush(bob, rejoined);

    expect(rejoined.hints().map((hint) => hint.type)).toEqual([
      "moment.created",
      "message.created",
      "notification.created",
    ]);
  });

  it("refuses the upgrade without a token", async () => {
    expect(await handshakeStatus(wsUrl, {})).toBe(401);
  });

  it("refuses the upgrade with a forged JWT", async () => {
    const forged = await new JwtService({ secret: "other-secret" }).signAsync({
      sub: alice.id,
      sid: crypto.randomUUID(),
      exp: Math.floor(Date.now() / 1000) + 60,
    });
    expect(
      await handshakeStatus(wsUrl, { Authorization: `Bearer ${forged}` })
    ).toBe(401);
  });

  it("refuses the upgrade with an expired JWT", async () => {
    const expired = await new JwtService({
      secret: process.env.JWT_SECRET!,
    }).signAsync({
      sub: alice.id,
      sid: crypto.randomUUID(),
      exp: Math.floor(Date.now() / 1000) - 60,
    });
    expect(
      await handshakeStatus(wsUrl, { Authorization: `Bearer ${expired}` })
    ).toBe(401);
  });

  it("closes an open socket with 4001 when its access token expires", async () => {
    // A real Auth Session, re-signed with the test app's random secret so the
    // token lives a few seconds instead of fifteen minutes.
    const jwt = new JwtService({ secret: process.env.JWT_SECRET! });
    const { sid } = jwt.decode<{ sid: string }>(await loginAs(t.url, alice));
    const exp = Math.floor(Date.now() / 1000) + 5;
    const shortLived = await jwt.signAsync({ sub: alice.id, sid, exp });

    const client = await HintClient.open(wsUrl, shortLived);
    open.push(client);
    const closed = new Promise<{ code: number; reason: string; at: number }>(
      (resolve) =>
        client.ws.once("close", (code, reason) =>
          resolve({ code, reason: reason.toString(), at: Date.now() })
        )
    );
    await hints.publishToFamily(momentHint(family.id));
    await flush(alice, client);
    expect(client.hints()).toHaveLength(2);

    const { code, reason, at } = await closed;
    expect({ code, reason }).toEqual({ code: 4001, reason: "Token expired" });
    // Not early: the token was still valid until `exp`.
    expect(at).toBeGreaterThanOrEqual(exp * 1000);
  }, 20_000);

  it("closes a signed-out session's open sockets with 4001 at once, and no others", async () => {
    const { accessToken, refreshToken } = await logIn(alice);
    const signedOut = await HintClient.open(wsUrl, accessToken);
    const otherDevice = await connect(alice);
    const otherProfile = await connect(mallory);
    open.push(signedOut);
    const closed = new Promise<{ code: number; reason: string }>((resolve) =>
      signedOut.ws.once("close", (code, reason) =>
        resolve({ code, reason: reason.toString() })
      )
    );

    await logOut(refreshToken);

    // The access token has fifteen minutes left: only the logout can close it.
    expect(await closed).toEqual({ code: 4001, reason: "Session ended" });
    await flush(alice, otherDevice);
    await flush(mallory, otherProfile);
    expect(otherDevice.ws.readyState).toBe(WebSocket.OPEN);
    expect(otherProfile.ws.readyState).toBe(WebSocket.OPEN);
  });

  it("refuses the upgrade once the Auth Session is signed out", async () => {
    const { accessToken, refreshToken } = await logIn(alice);
    await logOut(refreshToken);

    expect(
      await handshakeStatus(wsUrl, { Authorization: `Bearer ${accessToken}` })
    ).toBe(401);
  });

  it("keeps REST working on the same port", async () => {
    const res = await fetch(`${t.url}/health`);
    expect(res.status).toBe(200);
  });
});

describe("HintsGateway without JwtWsAdapter", () => {
  let app: NestFastifyApplication;
  let wsUrl: string;
  const previousSecret = process.env.JWT_SECRET;

  beforeAll(async () => {
    process.env.JWT_SECRET = "e2e-secret-not-real";
    const mod = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = mod.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    // Misconfiguration: the plain adapter performs no handshake check.
    app.useWebSocketAdapter(new WsAdapter(app));
    await app.listen(0, "127.0.0.1");
    wsUrl = (await app.getUrl()).replace(/^http/, "ws") + "/v1/realtime";
  });

  afterAll(async () => {
    await app?.close();
    if (previousSecret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previousSecret;
  });

  it("closes a connection that has no verified identity", async () => {
    const ws = new WebSocket(wsUrl);
    const code = await new Promise<number>((resolve, reject) => {
      ws.once("close", (closeCode) => resolve(closeCode));
      ws.once("error", reject);
    });
    expect(code).toBe(1008);
  });
});
