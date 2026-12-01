import { setTimeout as delay } from "node:timers/promises";
import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";
import { parseTrustProxy } from "../src/presentation/rate-limit/rate-limit.config.js";

const tooMany = { code: "TOO_MANY_REQUESTS", message: "Too many requests" };
const password = "correct horse battery staple";
const unknownEmail = () => `${crypto.randomUUID()}@example.test`;
let nextIp = 1;
// A fresh client address per test, so tests never share a counter.
const freshIp = () => `198.51.100.${nextIp++}`;

// Builds the real AppModule with the given env (limits are read when the module compiles).
async function startApp(env: Record<string, string>, trustProxy?: string) {
  const previous = Object.fromEntries(
    Object.keys(env).map((name) => [name, process.env[name]])
  );
  Object.assign(process.env, env);
  try {
    const module = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    const app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter({ trustProxy: parseTrustProxy(trustProxy) })
    );
    configureApp(app);
    useRealtimeAdapter(app);
    await app.listen(0, "127.0.0.1");
    return { app, url: await app.getUrl() };
  } finally {
    for (const [name, value] of Object.entries(previous)) {
      if (value === undefined) delete process.env[name];
      else process.env[name] = value;
    }
  }
}

function client(url: string) {
  return (route: "login" | "register", body: object, ip?: string) =>
    fetch(`${url}/v1/auth/${route}`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        ...(ip && { "X-Forwarded-For": ip }),
      },
      body: JSON.stringify(body),
    });
}

async function expectTooMany(response: Response) {
  expect(response.status).toBe(429);
  expect(await response.json()).toEqual(tooMany);
  const retryAfter = Number(response.headers.get("retry-after"));
  expect(Number.isInteger(retryAfter)).toBe(true);
  expect(retryAfter).toBeGreaterThanOrEqual(1);
  return retryAfter;
}

describe("Rate limits behind the trusted proxy", () => {
  let app: NestFastifyApplication;
  let post: ReturnType<typeof client>;
  const registered: string[] = [];

  beforeAll(async () => {
    let url: string;
    ({ app, url } = await startApp(
      {
        JWT_SECRET: crypto.randomUUID(),
        RATE_LIMIT_LOGIN_IP: "3/60",
        RATE_LIMIT_LOGIN_EMAIL: "2/60",
        RATE_LIMIT_REGISTER_IP: "2/60",
      },
      "127.0.0.1"
    ));
    post = client(url);
  });

  afterAll(async () => {
    await app?.get(PrismaService).profile.deleteMany({
      where: { email: { in: registered } },
    });
    await app?.close();
  });

  async function register(ip: string) {
    const email = unknownEmail();
    registered.push(email);
    return post("register", { email, password, displayName: "Rate" }, ip);
  }

  it("answers the attempt after the per-IP login limit with 429 and Retry-After", async () => {
    const ip = freshIp();
    for (let attempt = 0; attempt < 3; attempt += 1) {
      const response = await post(
        "login",
        { email: unknownEmail(), password },
        ip
      );
      expect(response.status).toBe(401);
    }
    const retryAfter = await expectTooMany(
      await post("login", { email: unknownEmail(), password }, ip)
    );
    expect(retryAfter).toBeLessThanOrEqual(60);
  });

  it("does not limit a different client IP", async () => {
    const ip = freshIp();
    for (let attempt = 0; attempt < 4; attempt += 1) {
      await post("login", { email: unknownEmail(), password }, ip);
    }
    const other = await post(
      "login",
      { email: unknownEmail(), password },
      freshIp()
    );
    expect(other.status).toBe(401);
  });

  it("limits one email across IPs, ignoring case and spaces", async () => {
    const email = unknownEmail();
    for (let attempt = 0; attempt < 2; attempt += 1) {
      const response = await post("login", { email, password }, freshIp());
      expect(response.status).toBe(401);
    }
    await expectTooMany(
      await post(
        "login",
        { email: `  ${email.toUpperCase()} `, password },
        freshIp()
      )
    );
    const otherEmail = await post(
      "login",
      { email: unknownEmail(), password },
      freshIp()
    );
    expect(otherEmail.status).toBe(401);
  });

  it("limits register per IP and leaves normal sign-up working", async () => {
    const ip = freshIp();
    expect((await register(ip)).status).toBe(201);
    expect((await register(ip)).status).toBe(201);
    await expectTooMany(await register(ip));

    const neighbour = freshIp();
    const created = await register(neighbour);
    expect(created.status).toBe(201);
    const login = await post(
      "login",
      { email: registered.at(-1), password },
      neighbour
    );
    expect(login.status).toBe(200);
  });
});

describe("Rate limits without a trusted proxy", () => {
  let app: NestFastifyApplication;
  let post: ReturnType<typeof client>;

  beforeAll(async () => {
    let url: string;
    ({ app, url } = await startApp({
      JWT_SECRET: crypto.randomUUID(),
      RATE_LIMIT_LOGIN_IP: "1/1",
      RATE_LIMIT_LOGIN_EMAIL: "100/60",
    }));
    post = client(url);
  });

  afterAll(() => app?.close());

  it("ignores a forged X-Forwarded-For and opens again after Retry-After", async () => {
    const attempt = (ip?: string) =>
      post("login", { email: unknownEmail(), password }, ip);
    expect((await attempt(freshIp())).status).toBe(401);
    const retryAfter = await expectTooMany(await attempt(freshIp()));

    await delay(retryAfter * 1000 + 100);
    expect((await attempt()).status).toBe(401);
  });
});

describe("Invite claim rate limits", () => {
  const secret = crypto.randomUUID();
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  const profileIds: string[] = [];

  beforeAll(async () => {
    ({ app, url } = await startApp(
      {
        JWT_SECRET: secret,
        RATE_LIMIT_CLAIM_IP: "3/60",
        RATE_LIMIT_CLAIM_USER: "2/60",
      },
      "127.0.0.1"
    ));
    prisma = app.get(PrismaService);
  });

  afterAll(async () => {
    await prisma?.profile.deleteMany({ where: { id: { in: profileIds } } });
    await app?.close();
  });

  // A signed-in Profile with a live Auth Session.
  async function signedIn() {
    const id = crypto.randomUUID();
    profileIds.push(id);
    await prisma.profile.create({
      data: {
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "Rate claim",
      },
    });
    const session = await prisma.authSession.create({
      data: { profile_id: id, expires_at: new Date(Date.now() + 60_000) },
    });
    return new JwtService({ secret }).signAsync(
      { sub: id, sid: session.id },
      { expiresIn: 60 }
    );
  }

  // Unknown tokens answer 410, so each call is a failed guess that still counts.
  function claim(accessToken: string, ip: string) {
    return fetch(`${url}/v1/invites/claim`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${accessToken}`,
        "X-Forwarded-For": ip,
      },
      body: JSON.stringify({ token: "0000-0000-0000-0000" }),
    });
  }

  it("limits one Profile across IPs and leaves other Profiles alone", async () => {
    const guesser = await signedIn();
    expect((await claim(guesser, freshIp())).status).toBe(410);
    expect((await claim(guesser, freshIp())).status).toBe(410);
    await expectTooMany(await claim(guesser, freshIp()));

    expect((await claim(await signedIn(), freshIp())).status).toBe(410);
  });

  it("limits one IP across Profiles and leaves other IPs alone", async () => {
    const ip = freshIp();
    for (let attempt = 0; attempt < 3; attempt += 1) {
      expect((await claim(await signedIn(), ip)).status).toBe(410);
    }
    await expectTooMany(await claim(await signedIn(), ip));

    expect((await claim(await signedIn(), freshIp())).status).toBe(410);
  });
});
