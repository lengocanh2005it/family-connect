import {
  Body,
  Controller,
  Get,
  HttpException,
  Post,
  UnauthorizedException,
  VERSION_NEUTRAL,
} from "@nestjs/common";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { IsString } from "class-validator";
import {
  ForbiddenError,
  NotFoundError,
  ConflictError,
  GoneError,
} from "../src/shared/domain-error.js";
import { configureApp } from "../src/configure-app.js";
import { AppUpdateRequiredError } from "../src/presentation/app-update-required.error.js";

class InputDto {
  @IsString() name!: string;
}

@Controller()
class ProbeController {
  @Get("probe") ok() {
    return { ok: true };
  }
  @Get("forbidden") forbidden() {
    throw new ForbiddenError("forbidden");
  }
  @Get("not-found") notFound() {
    throw new NotFoundError("missing");
  }
  @Get("conflict") conflict() {
    throw new ConflictError("conflict");
  }
  @Get("gone") gone() {
    throw new GoneError("gone");
  }
  @Get("unauthorized") unauthorized() {
    throw new UnauthorizedException();
  }
  @Get("upgrade-required") upgradeRequired() {
    throw new AppUpdateRequiredError("Minimum supported version is 1.0.0");
  }
  @Get("rate-limited") rateLimited() {
    throw new HttpException("too many requests", 429);
  }
  @Get("teapot") teapot() {
    throw new HttpException("teapot", 418);
  }
  @Get("unexpected") unexpected() {
    throw new Error("private stack");
  }
  @Post("validate") validate(@Body() body: InputDto) {
    return body;
  }
}

@Controller({ path: "health", version: VERSION_NEUTRAL })
class HealthProbeController {
  @Get() health() {
    return { status: "ok" };
  }
}

describe("foundation HTTP contract", () => {
  let app: NestFastifyApplication;
  let url: string;
  beforeAll(async () => {
    const module = await Test.createTestingModule({
      controllers: [ProbeController, HealthProbeController],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
  });
  afterAll(() => app.close());

  it.each([
    ["forbidden", 403, "FORBIDDEN"],
    ["not-found", 404, "NOT_FOUND"],
    ["conflict", 409, "CONFLICT"],
    ["gone", 410, "GONE"],
    ["unauthorized", 401, "UNAUTHORIZED"],
    ["upgrade-required", 426, "APP_UPDATE_REQUIRED"],
  ])("%s maps to envelope", async (path, status, code) => {
    const response = await fetch(`${url}/v1/${path}`);
    expect(response.status).toBe(status);
    expect(await response.json()).toEqual({
      code,
      message: expect.any(String),
    });
  });
  it("maps framework 404 to the NOT_FOUND envelope", async () => {
    const response = await fetch(`${url}/v1/does-not-exist`);
    expect(response.status).toBe(404);
    expect(await response.json()).toEqual({
      code: "NOT_FOUND",
      message: "Not found",
    });
  });
  it("maps 429 to the TOO_MANY_REQUESTS envelope", async () => {
    const response = await fetch(`${url}/v1/rate-limited`);
    expect(response.status).toBe(429);
    expect(await response.json()).toEqual({
      code: "TOO_MANY_REQUESTS",
      message: "Too many requests",
    });
  });
  it("maps an unlisted 4xx to 500 without an off-contract code", async () => {
    const response = await fetch(`${url}/v1/teapot`);
    expect(response.status).toBe(500);
    expect(await response.json()).toEqual({
      code: "INTERNAL_SERVER_ERROR",
      message: "Internal server error",
    });
  });
  it("hides unexpected details and stack", async () => {
    const response = await fetch(`${url}/v1/unexpected`);
    expect(response.status).toBe(500);
    const body = await response.text();
    expect(JSON.parse(body)).toEqual({
      code: "INTERNAL_SERVER_ERROR",
      message: "Internal server error",
    });
    expect(body).not.toContain("stack");
  });
  it("strips unknown body fields and validates required fields", async () => {
    const valid = await fetch(`${url}/v1/validate`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ name: "ok", extra: true }),
    });
    expect(await valid.json()).toEqual({ name: "ok" });
    const invalid = await fetch(`${url}/v1/validate`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ extra: true }),
    });
    expect(invalid.status).toBe(400);
    expect(await invalid.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Validation failed",
    });
  });
  it("maps malformed JSON to the 400 envelope", async () => {
    const response = await fetch(`${url}/v1/validate`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: "{not json",
    });
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Validation failed",
    });
  });
  it("versions business routes", async () => {
    expect((await fetch(`${url}/v1/probe`)).status).toBe(200);
    expect((await fetch(`${url}/probe`)).status).toBe(404);
    expect((await fetch(`${url}/health`)).status).toBe(200);
  });
});
