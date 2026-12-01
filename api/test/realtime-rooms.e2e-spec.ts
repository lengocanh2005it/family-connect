import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { createHash } from "node:crypto";
import WebSocket from "ws";
import { AppModule } from "../src/app.module.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { LogoutUseCase } from "../src/modules/auth/application/auth.use-cases.js";
import {
  FamilyRoomEviction,
  HintPublisher,
} from "../src/modules/realtime/application/hint-publisher.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";
import { handshakeStatus } from "./ws-handshake.js";

const SECRET = "e2e-secret-not-real-at-least-32-bytes";
const at = new Date("2026-12-02T08:30:00.000Z");

type Frame = { event: string; data?: Record<string, string> };

/** Opens a socket and resolves once the server says its rooms are ready. */
async function connect(url: string, token: string) {
  const ws = new WebSocket(url, {
    headers: { Authorization: `Bearer ${token}` },
  });
  const frames: Frame[] = [];
  const waiters: ((frame: Frame) => void)[] = [];
  ws.on("message", (raw) => {
    const frame = JSON.parse(raw.toString()) as Frame;
    const waiter = waiters.shift();
    if (waiter) waiter(frame);
    else frames.push(frame);
  });
  const next = () =>
    new Promise<Frame>((resolve) => {
      const frame = frames.shift();
      if (frame) resolve(frame);
      else waiters.push(resolve);
    });
  expect(await next()).toEqual({ event: "ready" });
  return { ws, next };
}

describe("Realtime rooms", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let publisher: HintPublisher;
  let eviction: FamilyRoomEviction;
  let wsUrl: string;
  const signer = new JwtService({ secret: SECRET });
  const previousSecret = process.env.JWT_SECRET;
  const profileIds: string[] = [];
  const familyIds: string[] = [];
  const sockets: WebSocket[] = [];

  /** A profile with one Auth Session, optionally ended, and its access token. */
  async function profile(ended = false, tokenSeconds = 60) {
    const id = crypto.randomUUID();
    profileIds.push(id);
    const created = await prisma.profile.create({
      data: {
        id,
        email: `${id}@example.test`,
        display_name: "Realtime fixture",
        password_hash: "fixture-only",
        auth_sessions: {
          create: {
            expires_at: new Date(Date.now() + 900_000),
            ended_at: ended ? new Date() : null,
          },
        },
      },
      include: { auth_sessions: true },
    });
    const sessionId = created.auth_sessions[0]!.id;
    const token = await signer.signAsync(
      { sub: id, sid: sessionId },
      { expiresIn: tokenSeconds }
    );
    return { id, sessionId, token };
  }

  async function family(
    members: { id: string; status?: "ACTIVE" | "INACTIVE" }[]
  ) {
    const created = await prisma.family.create({
      data: {
        name: "Realtime family",
        family_members: {
          create: members.map(({ id, status }, i) => ({
            user_id: id,
            role: i === 0 ? "OWNER" : "MEMBER",
            status: status ?? "ACTIVE",
          })),
        },
      },
    });
    familyIds.push(created.id);
    return created.id;
  }

  async function open(token: string) {
    const socket = await connect(wsUrl, token);
    sockets.push(socket.ws);
    return socket;
  }

  const moment = (familyId: string) => ({
    type: "moment.created" as const,
    familyId,
    momentId: crypto.randomUUID(),
    occurredAt: at,
  });

  /** A profile-only hint sent after the hint under test: whatever arrives first tells. */
  function sentinel(profileId: string) {
    const notificationId = crypto.randomUUID();
    publisher.publishToProfiles([profileId], {
      type: "notification.created",
      notificationId,
      occurredAt: at,
    });
    return notificationId;
  }

  beforeAll(async () => {
    process.env.JWT_SECRET = SECRET;
    const mod = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = mod.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    useRealtimeAdapter(app);
    await app.listen(0, "127.0.0.1");
    wsUrl = (await app.getUrl()).replace(/^http/, "ws") + "/v1/realtime";
    prisma = app.get(PrismaService);
    publisher = app.get(HintPublisher);
    eviction = app.get(FamilyRoomEviction);
  });

  afterAll(async () => {
    for (const ws of sockets) ws.close();
    await prisma.family.deleteMany({ where: { id: { in: familyIds } } });
    await prisma.profile.deleteMany({ where: { id: { in: profileIds } } });
    await app?.close();
    if (previousSecret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previousSecret;
  });

  it("delivers a family hint to an active member, with ids only", async () => {
    const member = await profile();
    const familyId = await family([member]);
    const socket = await open(member.token);

    const hint = moment(familyId);
    publisher.publishToFamily(familyId, hint);

    expect(await socket.next()).toEqual({
      event: "hint",
      data: {
        v: 1,
        type: "moment.created",
        familyId,
        momentId: hint.momentId,
        occurredAt: at.toISOString(),
      },
    });
  });

  it("does not deliver a family hint to an outsider or an inactive member", async () => {
    const owner = await profile();
    const outsider = await profile();
    const former = await profile();
    const familyId = await family([
      owner,
      { id: former.id, status: "INACTIVE" },
    ]);
    await family([outsider]);
    const outsiderSocket = await open(outsider.token);
    const formerSocket = await open(former.token);

    publisher.publishToFamily(familyId, moment(familyId));

    for (const [who, socket] of [
      [outsider, outsiderSocket],
      [former, formerSocket],
    ] as const) {
      const notificationId = sentinel(who.id);
      expect((await socket.next()).data).toMatchObject({ notificationId });
    }
  });

  it("stops delivering a family's hints to every socket of an evicted member", async () => {
    const owner = await profile();
    const member = await profile();
    const familyId = await family([owner, member]);
    const phone = await open(member.token);
    const tablet = await open(member.token);
    const ownerSocket = await open(owner.token);

    eviction.evictFromFamily(member.id, familyId);
    const hint = moment(familyId);
    publisher.publishToFamily(familyId, hint);

    expect((await ownerSocket.next()).data).toMatchObject({
      momentId: hint.momentId,
    });
    const notificationId = sentinel(member.id);
    for (const socket of [phone, tablet]) {
      expect((await socket.next()).data).toMatchObject({ notificationId });
    }
  });

  it("refuses the upgrade when the Auth Session has ended", async () => {
    const signedOut = await profile(true);
    expect(
      await handshakeStatus(wsUrl, {
        Authorization: `Bearer ${signedOut.token}`,
      })
    ).toBe(401);
  });

  it("closes the socket with 4001 when the access token expires", async () => {
    const member = await profile(false, 2);
    const { ws } = await open(member.token);

    const [code, reason] = await new Promise<[number, string]>((resolve) =>
      ws.once("close", (closeCode, closeReason) =>
        resolve([closeCode, closeReason.toString()])
      )
    );

    expect([code, reason]).toEqual([4001, "Token expired"]);
  });

  it("closes the socket with 4001 when its Auth Session is logged out", async () => {
    const member = await profile();
    const refreshToken = crypto.randomUUID();
    await prisma.refreshToken.create({
      data: {
        session_id: member.sessionId,
        token_hash: createHash("sha256").update(refreshToken).digest("hex"),
      },
    });
    const { ws } = await open(member.token);
    const closed = new Promise<[number, string]>((resolve) =>
      ws.once("close", (code, reason) => resolve([code, reason.toString()]))
    );

    await app.get(LogoutUseCase).execute(refreshToken);

    expect(await closed).toEqual([4001, "Session ended"]);
  });
});
