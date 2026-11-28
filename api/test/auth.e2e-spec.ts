import { jest } from "@jest/globals";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { AuthRepository } from "../src/modules/auth/application/auth.repository.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";
import type { AuthTokensDto } from "../src/modules/auth/presentation/dto/auth.dto.js";
import { Clock } from "../src/shared/clock.js";
import { handshakeStatus } from "./ws-handshake.js";

describe("Auth API with PostgreSQL", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let email: string;
  let time: number;
  const password = " 🙂🙂🙂🙂🙂🙂🙂🙂🙂🙂🙂🙂🙂 ";
  const previousSecret = process.env.JWT_SECRET;
  const previousMinimum = process.env.MIN_SUPPORTED_APP_VERSION;
  const unauthorized = { code: "UNAUTHORIZED", message: "Unauthorized" };

  beforeAll(async () => {
    process.env.JWT_SECRET = crypto.randomUUID();
    process.env.MIN_SUPPORTED_APP_VERSION = "2.0.0";
    const module = await Test.createTestingModule({ imports: [AppModule] })
      .overrideProvider(Clock)
      .useValue({ now: () => new Date(time) })
      .compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    useRealtimeAdapter(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
    prisma = app.get(PrismaService);
  });

  beforeEach(() => {
    email = `${crypto.randomUUID()}@example.test`;
    time = Date.now();
  });

  afterEach(async () => {
    await prisma?.profile.deleteMany({ where: { email } });
  });

  afterAll(async () => {
    await app?.close();
    if (previousSecret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previousSecret;
    if (previousMinimum === undefined)
      delete process.env.MIN_SUPPORTED_APP_VERSION;
    else process.env.MIN_SUPPORTED_APP_VERSION = previousMinimum;
  });

  function post(route: string, body: object, version = "2.0.0") {
    return fetch(`${url}/v1/auth/${route}`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Client-Platform": "android",
        "X-Client-Version": version,
      },
      body: JSON.stringify(body),
    });
  }

  function register() {
    return post("register", {
      email: `  ${email.toUpperCase()} `,
      password,
      displayName: "  Test Profile  ",
    });
  }

  async function login() {
    const result = await post("login", { email, password });
    expect(result.status).toBe(200);
    return (await result.json()) as AuthTokensDto;
  }

  function refresh(refreshToken: string) {
    return post("refresh", { refreshToken }, "1.0.0");
  }
  function logout(refreshToken: string) {
    return post("logout", { refreshToken }, "1.0.0");
  }
  const bearer = (accessToken: string) => ({
    Authorization: `Bearer ${accessToken}`,
    "X-Client-Platform": "android",
    "X-Client-Version": "2.0.0",
  });

  it("normalizes registration fields, preserves the password, and maps duplicate and invalid credentials", async () => {
    const outcomes = await Promise.all([register(), register()]);
    expect(outcomes.map(({ status }) => status).sort()).toEqual([201, 409]);
    const created = outcomes.find(({ status }) => status === 201)!;
    const { id } = (await created.json()) as { id: string };
    const profile = await prisma.profile.findUniqueOrThrow({ where: { id } });
    expect(profile.email).toBe(email);
    expect(profile.display_name).toBe("Test Profile");
    expect(profile.password_hash).toMatch(/^\$argon2id\$/);
    expect(await outcomes.find(({ status }) => status === 409)!.json()).toEqual(
      { code: "EMAIL_ALREADY_EXISTS", message: "Email already exists" }
    );

    const result = await post("login", {
      email: ` ${email.toUpperCase()} `,
      password,
    });
    expect(result.status).toBe(200);
    expect(await result.json()).toEqual({
      accessToken: expect.any(String),
      refreshToken: expect.stringMatching(/^[A-Za-z0-9_-]{43}$/),
      expiresIn: 900,
    });
    for (const response of [
      await post("login", { email, password: password.trim() }),
      await post("login", { email: "missing@example.test", password }),
    ]) {
      expect(response.status).toBe(401);
      expect(await response.json()).toEqual(unauthorized);
    }
  });

  it("enforces minimum versions only on register and login and validates refresh bodies", async () => {
    for (const route of ["register", "login"]) {
      const result = await post(
        route,
        { email, password, displayName: "Profile" },
        "1.0.0"
      );
      expect(result.status).toBe(426);
      expect(await result.json()).toMatchObject({
        code: "APP_UPDATE_REQUIRED",
      });
    }
    for (const route of ["refresh", "logout"]) {
      for (const body of [
        {},
        { refreshToken: 42 },
        { refreshToken: "invalid" },
      ]) {
        const result = await post(route, body, "1.0.0");
        expect(result.status).toBe(400);
        expect(await result.json()).toEqual({
          code: "VALIDATION_FAILED",
          message: "Validation failed",
        });
      }
    }
    const unknown = Buffer.alloc(32, 1).toString("base64url");
    expect((await refresh(unknown)).status).toBe(401);
    const signedOut = await logout(unknown);
    expect(signedOut.status).toBe(204);
    expect(await signedOut.text()).toBe("");
  });

  it("rotates once after the access JWT expires and leaves the replacement valid", async () => {
    expect((await register()).status).toBe(201);
    const first = await login();
    time += 901_000;
    const outcomes = await Promise.all([
      refresh(first.refreshToken),
      refresh(first.refreshToken),
    ]);
    expect(outcomes.map(({ status }) => status).sort()).toEqual([200, 401]);
    const replacement = (await outcomes
      .find(({ status }) => status === 200)!
      .json()) as AuthTokensDto;
    expect(replacement.refreshToken).not.toBe(first.refreshToken);
    expect((await refresh(replacement.refreshToken)).status).toBe(200);
  });

  it("returns VALIDATION_FAILED for Auth bodies rejected by the HTTP parser", async () => {
    for (const [contentType, body] of [
      ["application/octet-stream", "not JSON"],
      [
        "application/json",
        JSON.stringify({ refreshToken: "x".repeat(1_048_576) }),
      ],
    ] as const) {
      const response = await fetch(`${url}/v1/auth/refresh`, {
        method: "POST",
        headers: { "Content-Type": contentType },
        body,
      });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        code: "VALIDATION_FAILED",
        message: "Validation failed",
      });
    }
  });

  it("ends the matching session via a rotated token even when logout races a refresh", async () => {
    const registration = await register();
    expect(registration.status).toBe(201);
    const { id } = (await registration.json()) as { id: string };
    const family = await prisma.family.create({
      data: {
        name: "Auth fixture",
        family_members: { create: { user_id: id, role: "OWNER" } },
      },
    });
    try {
      const first = await login();
      const other = await login();
      const rotated = (await (
        await refresh(first.refreshToken)
      ).json()) as AuthTokensDto;
      const familyStatus = (accessToken: string) =>
        fetch(`${url}/v1/families/${family.id}`, {
          headers: bearer(accessToken),
        }).then(({ status }) => status);
      const socketStatus = (accessToken: string) =>
        handshakeStatus(
          url.replace(/^http/, "ws") + "/v1/realtime",
          bearer(accessToken)
        );
      expect(await familyStatus(rotated.accessToken)).toBe(200);
      expect(await socketStatus(rotated.accessToken)).toBe(101);

      const repository = app.get(AuthRepository);
      const endSession = repository.endSession.bind(repository);
      let logoutWaiting!: () => void;
      let continueLogout!: () => void;
      const logoutStarted = new Promise<void>((resolve) => {
        logoutWaiting = resolve;
      });
      const refreshFinished = new Promise<void>((resolve) => {
        continueLogout = resolve;
      });
      const intercept = jest
        .spyOn(repository, "endSession")
        .mockImplementationOnce(async (hash) => {
          logoutWaiting();
          await refreshFinished;
          return endSession(hash);
        });
      const ending = logout(first.refreshToken);
      try {
        await Promise.race([
          logoutStarted,
          ending.then(() => {
            throw new Error("Logout finished before it reached storage");
          }),
        ]);
        time += 1_000;
        const racing = await refresh(rotated.refreshToken);
        expect(racing.status).toBe(200);
        const pair = (await racing.json()) as AuthTokensDto;
        expect(pair.accessToken).not.toBe(rotated.accessToken);
        continueLogout();
        expect((await ending).status).toBe(204);
        expect(await familyStatus(pair.accessToken)).toBe(401);
        expect((await refresh(pair.refreshToken)).status).toBe(401);
      } finally {
        continueLogout();
        intercept.mockRestore();
        await ending;
      }
      expect((await refresh(rotated.refreshToken)).status).toBe(401);
      expect(await familyStatus(rotated.accessToken)).toBe(401);
      expect(await socketStatus(rotated.accessToken)).toBe(401);
      expect(await familyStatus(other.accessToken)).toBe(200);
      expect(await socketStatus(other.accessToken)).toBe(101);
      expect((await logout(first.refreshToken)).status).toBe(204);
    } finally {
      await prisma.family.delete({ where: { id: family.id } });
    }
  });
});
