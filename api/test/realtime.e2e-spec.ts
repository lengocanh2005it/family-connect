import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { WsAdapter } from "@nestjs/platform-ws";
import { Test } from "@nestjs/testing";
import WebSocket from "ws";
import { AppModule } from "../src/app.module.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";
import { handshakeStatus } from "./ws-handshake.js";

const SECRET = "e2e-secret-not-real-at-least-32-bytes";

describe("WebSocket /v1/realtime", () => {
  let app: NestFastifyApplication;
  let wsUrl: string;
  let profileId: string;
  let sessionId: string;
  let prisma: PrismaService;
  const signer = new JwtService({ secret: SECRET });
  const previousSecret = process.env.JWT_SECRET;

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
  });

  // The e2e harness empties the database before each test, so seed per test.
  beforeEach(async () => {
    profileId = crypto.randomUUID();
    const profile = await prisma.profile.create({
      data: {
        id: profileId,
        email: `${profileId}@example.test`,
        display_name: "Realtime fixture",
        password_hash: "fixture-only",
        auth_sessions: {
          create: { expires_at: new Date(Date.now() + 900_000) },
        },
      },
      include: { auth_sessions: true },
    });
    sessionId = profile.auth_sessions[0]!.id;
  });

  afterAll(async () => {
    await app?.close();
    if (previousSecret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previousSecret;
  });

  it("accepts a valid JWT and answers echo with a hint", async () => {
    const token = await signer.signAsync(
      { sub: profileId, sid: sessionId },
      { expiresIn: 60 }
    );
    const ws = new WebSocket(wsUrl, {
      headers: { Authorization: `Bearer ${token}` },
    });
    await new Promise((resolve, reject) =>
      ws.once("open", resolve).once("error", reject)
    );

    const reply = new Promise<unknown>((resolve) =>
      ws.once("message", (raw) => resolve(JSON.parse(raw.toString())))
    );
    ws.send(JSON.stringify({ event: "echo", data: { ping: 1 } }));

    expect(await reply).toEqual({
      event: "hint",
      data: { type: "echo", userId: profileId, echo: { ping: 1 } },
    });
    ws.close();
  });

  it("refuses the upgrade without a token", async () => {
    expect(await handshakeStatus(wsUrl, {})).toBe(401);
  });

  it("refuses the upgrade with an invalid JWT", async () => {
    const forged = await new JwtService({ secret: "other-secret" }).signAsync({
      sub: profileId,
      sid: sessionId,
      exp: Math.floor(Date.now() / 1000) + 60,
    });
    expect(
      await handshakeStatus(wsUrl, { Authorization: `Bearer ${forged}` })
    ).toBe(401);
  });

  it("refuses the upgrade with an expired JWT", async () => {
    const expired = await signer.signAsync({
      sub: profileId,
      sid: sessionId,
      exp: Math.floor(Date.now() / 1000) - 60,
    });
    expect(
      await handshakeStatus(wsUrl, { Authorization: `Bearer ${expired}` })
    ).toBe(401);
  });

  it("keeps REST working on the same port", async () => {
    const res = await fetch(
      wsUrl.replace(/^ws/, "http").replace("/v1/realtime", "/health")
    );
    expect(res.status).toBe(200);
  });
});

describe("HintsGateway without JwtWsAdapter", () => {
  let app: NestFastifyApplication;
  let wsUrl: string;
  const previousSecret = process.env.JWT_SECRET;

  beforeAll(async () => {
    process.env.JWT_SECRET = SECRET;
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
