import { VersioningType } from "@nestjs/common";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { DocumentBuilder, OpenAPIObject, SwaggerModule } from "@nestjs/swagger";
import { ChatModule } from "../chat.module.js";

describe("chat contract in Swagger", () => {
  let app: NestFastifyApplication;
  let doc: OpenAPIObject;

  beforeAll(async () => {
    const moduleRef = await Test.createTestingModule({
      imports: [ChatModule],
    }).compile();
    app = moduleRef.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    app.enableVersioning({ type: VersioningType.URI, defaultVersion: "1" });
    await app.init();
    doc = SwaggerModule.createDocument(app, new DocumentBuilder().build());
  });

  afterAll(() => app.close());

  it("publishes the conversation endpoints under /v1", () => {
    expect(
      doc.paths["/v1/families/{id}/conversations/group"]?.get
    ).toBeDefined();
    expect(doc.paths["/v1/conversations/{id}/messages"]?.post).toBeDefined();
    expect(doc.paths["/v1/conversations/{id}/messages"]?.get).toBeDefined();
  });

  it("never lets the client name the sender", () => {
    const schema = doc.components?.schemas?.SendMessageDto as {
      properties: Record<string, unknown>;
    };
    expect(Object.keys(schema.properties).sort()).toEqual([
      "body",
      "clientMessageId",
    ]);
  });
});
