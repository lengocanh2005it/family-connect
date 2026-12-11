import { Controller, Get, VERSION_NEUTRAL } from "@nestjs/common";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { configureApp } from "../src/configure-app.js";
import { clientHeaders, startTestApp, type TestApp } from "./support/index.js";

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
// can reach the update screen with a valid session or leave cleanly. The
// exemption sits on the real handlers, so the probe controllers above cannot
// show it. auth.e2e-spec covers the full session flow from an old build; here
// each exemption has its own test, which goes red when that exemption is removed.
describe("minimum app version on the real Auth routes", () => {
  let api: TestApp;
  const oldBuild = {
    ...clientHeaders,
    "Content-Type": "application/json",
    "X-Client-Version": "1.0.0",
  };
  // Well-formed (32 bytes, base64url) but matches no Auth Session.
  const unknownToken = {
    refreshToken: Buffer.alloc(32, 7).toString("base64url"),
  };

  beforeAll(async () => {
    api = await startTestApp({ env: { MIN_SUPPORTED_APP_VERSION: "1.2.0" } });
  });
  afterAll(() => api?.close());

  function post(route: string, body: object) {
    return fetch(`${api.url}/v1/auth/${route}`, {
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
    expect(await response.json()).toMatchObject({
      code: "APP_UPDATE_REQUIRED",
    });
  });

  // Past the version guard: the token is checked (401), not the build (426).
  it("lets an old build refresh", async () => {
    expect((await post("refresh", unknownToken)).status).toBe(401);
  });

  it("lets an old build log out", async () => {
    expect((await post("logout", unknownToken)).status).toBe(204);
  });

  it("answers the real /health for an old build", async () => {
    const response = await fetch(`${api.url}/health`, { headers: oldBuild });
    expect(response.status).toBe(200);
  });

  // An invite link opens in a browser, which sends no client headers at all,
  // and Android fetches assetlinks.json the same way to verify App Links.
  it("serves the /join invite page to a browser", async () => {
    const response = await fetch(`${api.url}/join`);
    expect(response.status).toBe(200);
  });

  it("serves assetlinks.json without client headers", async () => {
    const response = await fetch(`${api.url}/.well-known/assetlinks.json`);
    expect(response.status).toBe(200);
  });
});
