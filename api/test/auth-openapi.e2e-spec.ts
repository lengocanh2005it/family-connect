import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import type { OpenAPIObject } from "@nestjs/swagger";
import { Test } from "@nestjs/testing";
import { configureApp } from "../src/configure-app.js";
import { createApiDocument } from "../src/configure-swagger.js";
import { HealthController } from "../src/health.controller.js";

describe("Auth OpenAPI", () => {
  let app: NestFastifyApplication;
  let document: OpenAPIObject;

  beforeAll(async () => {
    const module = await Test.createTestingModule({
      controllers: [HealthController],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    await app.init();
    document = createApiDocument(app);
  });

  afterAll(async () => {
    await app?.close();
  });

  it.each([
    ["register", "RegisterRequestDto", ["201", "400", "409", "426"]],
    ["login", "LoginRequestDto", ["200", "400", "401", "426"]],
    ["refresh", "RefreshTokenRequestDto", ["200", "400", "401"]],
    ["logout", "RefreshTokenRequestDto", ["204", "400"]],
  ])("documents POST /v1/auth/%s", (route, requestModel, statuses) => {
    const operation = document.paths[`/v1/auth/${route}`]?.post;
    expect(operation).toMatchObject({
      security: [],
      parameters: [
        { name: "X-Client-Platform", in: "header" },
        { name: "X-Client-Version", in: "header" },
      ],
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: { $ref: `#/components/schemas/${requestModel}` },
          },
        },
      },
    });
    expect(Object.keys(operation?.responses ?? {})).toEqual(statuses);
  });

  it("defines the input fields and the two success response schemas", () => {
    const schemas = document.components?.schemas;
    expect(schemas?.RegisterRequestDto).toMatchObject({
      required: expect.arrayContaining(["email", "password", "displayName"]),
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
      required: expect.arrayContaining(["email", "password"]),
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
    expect(
      document.paths["/v1/auth/register"]?.post?.responses["201"]
    ).toMatchObject({
      content: {
        "application/json": {
          schema: { $ref: "#/components/schemas/RegisteredProfileDto" },
        },
      },
    });
    expect(schemas?.AuthTokensDto).toMatchObject({
      required: expect.arrayContaining([
        "accessToken",
        "refreshToken",
        "expiresIn",
      ]),
      properties: {
        accessToken: { type: "string" },
        refreshToken: { type: "string" },
        expiresIn: { type: "integer", maximum: 900 },
      },
    });
    for (const route of ["login", "refresh"]) {
      expect(
        document.paths[`/v1/auth/${route}`]?.post?.responses["200"]
      ).toMatchObject({
        content: {
          "application/json": {
            schema: { $ref: "#/components/schemas/AuthTokensDto" },
          },
        },
      });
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
  ])("shows the shared error envelope for %s %s", (route, status, code) => {
    expect(
      document.paths[`/v1/auth/${route}`]?.post?.responses[status]
    ).toMatchObject({
      content: {
        "application/json": {
          schema: { $ref: "#/components/schemas/ErrorResponseDto" },
          example: { code, message: expect.any(String) },
        },
      },
    });
  });
});
