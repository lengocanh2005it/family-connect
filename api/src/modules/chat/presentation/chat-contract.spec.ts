import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { OpenAPIObject } from "@nestjs/swagger";
import { configureApp } from "../../../configure-app.js";
import { createApiDocument } from "../../../configure-swagger.js";
import { AccessTokenVerifier } from "../../auth/application/access-token.js";
import {
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  MarkConversationReadUseCase,
  SendMessageUseCase,
} from "../application/chat.use-cases.js";
import { OpenDirectConversationUseCase } from "../application/direct-conversation.use-cases.js";
import { ChatController } from "./chat.controller.js";

describe("chat contract in Swagger", () => {
  let app: NestFastifyApplication;
  let doc: OpenAPIObject;

  beforeAll(async () => {
    // Only the controller's decorators matter here, so its collaborators are stubs.
    const moduleRef = await Test.createTestingModule({
      controllers: [ChatController],
      providers: [
        GetGroupConversationUseCase,
        SendMessageUseCase,
        ListMessagesUseCase,
        MarkConversationReadUseCase,
        OpenDirectConversationUseCase,
        AccessTokenVerifier,
      ].map((provide) => ({ provide, useValue: {} })),
    }).compile();
    app = moduleRef.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    await app.init();
    doc = createApiDocument(app);
  });

  afterAll(() => app.close());

  it("publishes the conversation endpoints under /v1", () => {
    expect(
      doc.paths["/v1/families/{id}/conversations/group"]?.get
    ).toBeDefined();
    expect(doc.paths["/v1/conversations/{id}/messages"]?.post).toBeDefined();
    expect(doc.paths["/v1/conversations/{id}/messages"]?.get).toBeDefined();
    expect(
      doc.paths["/v1/families/{id}/conversations/direct"]?.post
    ).toBeDefined();
  });

  it("marks a conversation read with 204 and no body, hidden behind 404 (F19)", () => {
    const read = doc.paths["/v1/conversations/{id}/read"]?.post;
    expect(read?.requestBody).toBeUndefined();
    expect(Object.keys(read?.responses ?? {}).sort()).toEqual(
      expect.arrayContaining(["204", "401", "404"])
    );
    expect(read?.responses["204"]).not.toHaveProperty("content");
  });

  it("opens a DM by the other member's id and answers with that peer", () => {
    const request = doc.components?.schemas?.OpenDirectConversationDto as {
      properties: Record<string, unknown>;
    };
    expect(Object.keys(request.properties)).toEqual(["userId"]);
    const response = doc.components?.schemas?.DirectConversationResponseDto as {
      properties: Record<string, unknown>;
    };
    expect(response.properties).toHaveProperty("peerUserId");
  });

  it("describes sending as any message type, not only text", () => {
    const send = doc.paths["/v1/conversations/{id}/messages"]?.post;
    expect(send?.summary).toBe("Send a message");
  });

  it("never lets the client name the sender", () => {
    const schema = doc.components?.schemas?.SendMessageDto as {
      properties: Record<string, unknown>;
    };
    expect(Object.keys(schema.properties).sort()).toEqual([
      "body",
      "clientMessageId",
      "location",
      "mediaId",
      "type",
    ]);
  });

  it("documents the validation codes returned by the HTTP filter", () => {
    const sendValidation =
      doc.paths["/v1/conversations/{id}/messages"]?.post?.responses["400"];
    const listValidation =
      doc.paths["/v1/conversations/{id}/messages"]?.get?.responses["400"];

    expect(
      sendValidation && "description" in sendValidation
        ? sendValidation.description
        : ""
    ).toContain("VALIDATION_FAILED");
    expect(
      listValidation && "description" in listValidation
        ? listValidation.description
        : ""
    ).toContain("VALIDATION_FAILED");
  });
});
