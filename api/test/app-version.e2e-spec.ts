import { Controller, Get, VERSION_NEUTRAL } from "@nestjs/common";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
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
