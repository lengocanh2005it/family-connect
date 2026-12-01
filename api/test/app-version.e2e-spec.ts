import { Controller, Get, VERSION_NEUTRAL } from "@nestjs/common";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";
import { configureApp } from "../src/configure-app.js";

@Controller()
class VersionProbeController {
  @Get("version-probe") probe() {
    return { ok: true };
  }
}

@Controller({ path: "health", version: VERSION_NEUTRAL })
class HealthProbeController {
  @Get() health() {
    return { status: "ok" };
  }
}

describe("minimum app version", () => {
  let app: NestFastifyApplication;
  let url: string;

  beforeAll(async () => {
    process.env.MIN_SUPPORTED_APP_VERSION = "1.2.0";
    const module = await Test.createTestingModule({
      controllers: [VersionProbeController, HealthProbeController],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
  });

  afterAll(async () => {
    await app.close();
    delete process.env.MIN_SUPPORTED_APP_VERSION;
  });

  it("accepts a supported Android build", async () => {
    const response = await fetch(`${url}/v1/version-probe`, {
      headers: {
        "x-client-platform": "android",
        "x-client-version": "1.2.0",
      },
    });
    expect(response.status).toBe(200);
  });

  it("rejects an old Android build with 426 APP_UPDATE_REQUIRED", async () => {
    const response = await fetch(`${url}/v1/version-probe`, {
      headers: {
        "x-client-platform": "android",
        "x-client-version": "1.1.9",
      },
    });
    expect(response.status).toBe(426);
    expect(await response.json()).toEqual({
      code: "APP_UPDATE_REQUIRED",
      message: "Minimum supported version is 1.2.0",
    });
  });

  it("rejects a request without version headers", async () => {
    const response = await fetch(`${url}/v1/version-probe`);
    expect(response.status).toBe(426);
    expect(await response.json()).toEqual({
      code: "APP_UPDATE_REQUIRED",
      message: "Minimum supported version is 1.2.0",
    });
  });

  it("keeps /health version-neutral", async () => {
    expect((await fetch(`${url}/health`)).status).toBe(200);
  });
});

// Section 6.7.4: an old build must still be able to refresh and log out, so it
// can reach the update screen with a valid session or leave cleanly.
describe("minimum app version on the real Auth routes", () => {
  let app: NestFastifyApplication;
  let url: string;
  const previous = {
    secret: process.env.JWT_SECRET,
    minimum: process.env.MIN_SUPPORTED_APP_VERSION,
  };
  const oldBuild = {
    "Content-Type": "application/json",
    "X-Client-Platform": "android",
    "X-Client-Version": "1.0.0",
  };

  beforeAll(async () => {
    process.env.JWT_SECRET = crypto.randomUUID();
    process.env.MIN_SUPPORTED_APP_VERSION = "1.2.0";
    const module = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    useRealtimeAdapter(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
  });

  afterAll(async () => {
    await app?.close();
    for (const [key, value] of [
      ["JWT_SECRET", previous.secret],
      ["MIN_SUPPORTED_APP_VERSION", previous.minimum],
    ] as const) {
      if (value === undefined) delete process.env[key];
      else process.env[key] = value;
    }
  });

  function post(route: string, body: object) {
    return fetch(`${url}/v1/auth/${route}`, {
      method: "POST",
      headers: oldBuild,
      body: JSON.stringify(body),
    });
  }

  it("still refuses login from an old build", async () => {
    const response = await post("login", {
      email: "old-build@example.test",
      password: "irrelevant-password",
    });
    expect(response.status).toBe(426);
  });

  it("lets an old build refresh and log out", async () => {
    // Well-formed (32 random bytes, base64url) but matches no Auth Session.
    const unknownToken = {
      refreshToken: Buffer.alloc(32, 7).toString("base64url"),
    };
    // Past the version guard: the token is checked (401), not the build (426).
    expect((await post("refresh", unknownToken)).status).toBe(401);
    expect((await post("logout", unknownToken)).status).toBe(204);
  });
});
