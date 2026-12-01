import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import type { OpenAPIObject } from "@nestjs/swagger";
import { Test } from "@nestjs/testing";
import { configureApp } from "../src/configure-app.js";
import { createApiDocument } from "../src/configure-swagger.js";
import { HealthController } from "../src/health.controller.js";
import {
  LoginUseCase,
  LogoutUseCase,
  RefreshUseCase,
  RegisterUseCase,
} from "../src/modules/auth/application/auth.use-cases.js";
import { AuthController } from "../src/modules/auth/presentation/auth.controller.js";
import { RateLimitModule } from "../src/presentation/rate-limit/rate-limit.module.js";

function expectJsonSchema(body: unknown, model: string) {
  expect(body).toHaveProperty(
    "content.application/json.schema.$ref",
    `#/components/schemas/${model}`
  );
}

describe("Auth OpenAPI", () => {
  let app: NestFastifyApplication;
  let document: OpenAPIObject;

  beforeAll(async () => {
    const module = await Test.createTestingModule({
      imports: [RateLimitModule],
      controllers: [HealthController, AuthController],
      providers: [
        RegisterUseCase,
        LoginUseCase,
        RefreshUseCase,
        LogoutUseCase,
      ].map((provide) => ({ provide, useValue: {} })),
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    await app.init();
    document = createApiDocument(app);
  });

  afterAll(() => app?.close());

  it.each([
    ["register", "RegisterRequestDto", ["201", "400", "409", "426", "429"]],
    ["login", "LoginRequestDto", ["200", "400", "401", "426", "429"]],
    ["refresh", "RefreshTokenRequestDto", ["200", "400", "401"]],
    ["logout", "RefreshTokenRequestDto", ["204", "400"]],
  ])("documents POST /v1/auth/%s", (route, requestModel, statuses) => {
    const operation = document.paths[`/v1/auth/${route}`]?.post;
    expect(operation).toMatchObject({
      security: [],
      parameters: [
        { name: "X-Client-Platform", in: "header", required: true },
        { name: "X-Client-Version", in: "header", required: true },
      ],
      requestBody: { required: true },
    });
    expectJsonSchema(operation?.requestBody, requestModel);
    expect(Object.keys(operation?.responses ?? {})).toEqual(statuses);
  });

  it("defines the input fields and the two success response schemas", () => {
    const schemas = document.components?.schemas;
    expect(schemas?.RegisterRequestDto).toMatchObject({
      required: ["email", "password", "displayName"],
      properties: {
        email: { type: "string" },
        password: {
          type: "string",
          writeOnly: true,
          minLength: 15,
          maxLength: 128,
        },
        displayName: { type: "string" },
      },
    });
    expect(schemas?.LoginRequestDto).toMatchObject({
      required: ["email", "password"],
      properties: { password: { type: "string", writeOnly: true } },
    });
    for (const schema of ["RegisterRequestDto", "LoginRequestDto"]) {
      expect(schemas?.[schema]).not.toHaveProperty("properties.email.format");
    }
    expect(schemas?.RefreshTokenRequestDto).toMatchObject({
      required: ["refreshToken"],
    });
    expect(schemas?.RegisteredProfileDto).toMatchObject({
      required: ["id"],
      properties: { id: { type: "string", format: "uuid" } },
    });
    expect(schemas?.AuthTokensDto).toMatchObject({
      required: ["accessToken", "refreshToken", "expiresIn"],
      properties: {
        accessToken: { type: "string" },
        refreshToken: { type: "string" },
        expiresIn: { type: "integer", maximum: 900 },
      },
    });
    for (const [route, status, model] of [
      ["register", "201", "RegisteredProfileDto"],
      ["login", "200", "AuthTokensDto"],
      ["refresh", "200", "AuthTokensDto"],
    ] as const) {
      expectJsonSchema(
        document.paths[`/v1/auth/${route}`]?.post?.responses[status],
        model
      );
    }
    expect(
      document.paths["/v1/auth/logout"]?.post?.responses["204"]
    ).not.toHaveProperty("content");
    expect(document.paths["/health"]?.get).toBeDefined();
  });

  it.each([
    ["register", "400", "VALIDATION_FAILED"],
    ["register", "409", "EMAIL_ALREADY_EXISTS"],
    ["register", "426", "APP_UPDATE_REQUIRED"],
    ["login", "401", "UNAUTHORIZED"],
    ["refresh", "401", "UNAUTHORIZED"],
    ["register", "429", "TOO_MANY_REQUESTS"],
    ["login", "429", "TOO_MANY_REQUESTS"],
  ])("shows the shared error envelope for %s %s", (route, status, code) => {
    const response =
      document.paths[`/v1/auth/${route}`]?.post?.responses[status];
    expectJsonSchema(response, "ErrorResponseDto");
    expect(response).toHaveProperty("content.application/json.example", {
      code,
      message: expect.any(String),
    });
  });

  it.each([
    ["register", ["RATE_LIMIT_REGISTER_IP"]],
    ["login", ["RATE_LIMIT_LOGIN_IP", "RATE_LIMIT_LOGIN_EMAIL"]],
  ])("documents Retry-After and the %s limit variables", (route, names) => {
    const response = document.paths[`/v1/auth/${route}`]?.post?.responses[
      "429"
    ] as { description: string; headers?: object };
    expect(response.headers).toHaveProperty("Retry-After.schema", {
      type: "integer",
      minimum: 1,
    });
    for (const name of names) expect(response.description).toContain(name);
  });
});
