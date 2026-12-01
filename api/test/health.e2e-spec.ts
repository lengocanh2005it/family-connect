import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { SwaggerModule, type OpenAPIObject } from "@nestjs/swagger";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { createPublishedApiDocument } from "../src/configure-swagger.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

describe("GET /health", () => {
  let app: NestFastifyApplication;
  let url: string;
  const previousSecret = process.env.JWT_SECRET;

  beforeAll(async () => {
    process.env.JWT_SECRET = crypto.randomUUID();
    const mod = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = mod.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    useRealtimeAdapter(app);
    SwaggerModule.setup("docs", app, await createPublishedApiDocument(app), {
      ui: false,
    });
    // real listener + fetch: fastify's app.inject pulls an ESM-only dep that Jest can't load
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
  });

  afterAll(async () => {
    await app?.close();
    if (previousSecret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previousSecret;
  });

  it("returns ok", async () => {
    const res = await fetch(`${url}/health`);
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ status: "ok" });
  });

  it("does not expose chat contract handlers before membership authorization exists", async () => {
    const conversationId = crypto.randomUUID();
    const clientMessageId = crypto.randomUUID();
    const requests = [
      fetch(`${url}/v1/families/${crypto.randomUUID()}/conversations/group`),
      fetch(`${url}/v1/conversations/${conversationId}/messages`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ clientMessageId, body: "hello" }),
      }),
      fetch(`${url}/v1/conversations/${conversationId}/messages`),
    ];

    expect(
      (await Promise.all(requests)).map((response) => response.status)
    ).toEqual([404, 404, 404]);
  });

  it("publishes the chat contract in the served Swagger document", async () => {
    const response = await fetch(`${url}/docs-json`);
    expect(response.status).toBe(200);
    const document = (await response.json()) as OpenAPIObject;

    expect(
      document.paths["/v1/families/{id}/conversations/group"]?.get
    ).toBeDefined();
    expect(
      document.paths["/v1/conversations/{id}/messages"]?.post
    ).toBeDefined();
    expect(
      document.paths["/v1/conversations/{id}/messages"]?.get
    ).toBeDefined();
    expect(document.components?.schemas).toHaveProperty("SendMessageDto");
    expect(document.components?.schemas).toHaveProperty(
      "MessagePageResponseDto"
    );
    // The rest of the API is still there.
    expect(document.paths["/v1/auth/login"]?.post).toBeDefined();
  });
});
