import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { OpenAPIObject } from "@nestjs/swagger";
import { configureApp } from "../../../configure-app.js";
import { createApiDocument } from "../../../configure-swagger.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { CreateCommentUseCase } from "../application/create-comment.use-case.js";
import { CreateMomentUseCase } from "../application/create-moment.use-case.js";
import { DeleteCommentUseCase } from "../application/delete-comment.use-case.js";
import { DeleteMomentUseCase } from "../application/delete-moment.use-case.js";
import { ListFamilyMomentsUseCase } from "../application/list-family-moments.use-case.js";
import { ListMomentCommentsUseCase } from "../application/list-moment-comments.use-case.js";
import { UpdateCommentUseCase } from "../application/update-comment.use-case.js";
import { UpdateMomentUseCase } from "../application/update-moment.use-case.js";
import { MomentsController } from "./moments.controller.js";

describe("moments & comments contract in Swagger", () => {
  let app: NestFastifyApplication;
  let doc: OpenAPIObject;

  beforeAll(async () => {
    const moduleRef = await Test.createTestingModule({
      controllers: [MomentsController],
      providers: [
        { provide: CreateMomentUseCase, useValue: {} },
        { provide: UpdateMomentUseCase, useValue: {} },
        { provide: DeleteMomentUseCase, useValue: {} },
        { provide: ListFamilyMomentsUseCase, useValue: {} },
        { provide: CreateCommentUseCase, useValue: {} },
        { provide: UpdateCommentUseCase, useValue: {} },
        { provide: DeleteCommentUseCase, useValue: {} },
        { provide: ListMomentCommentsUseCase, useValue: {} },
      ],
    })
      .overrideGuard(JwtAuthGuard)
      .useValue({ canActivate: () => true })
      .compile();

    app = moduleRef.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    await app.init();
    doc = createApiDocument(app);
  });

  afterAll(() => app.close());

  it("publishes all Moment and Comment endpoints under /v1", () => {
    expect(doc.paths["/v1/families/{id}/moments"]?.post).toBeDefined();
    expect(doc.paths["/v1/families/{id}/moments"]?.get).toBeDefined();
    expect(doc.paths["/v1/moments/{id}"]?.patch).toBeDefined();
    expect(doc.paths["/v1/moments/{id}"]?.delete).toBeDefined();
    expect(doc.paths["/v1/moments/{id}/comments"]?.post).toBeDefined();
    expect(doc.paths["/v1/moments/{id}/comments"]?.get).toBeDefined();
    expect(doc.paths["/v1/comments/{id}"]?.patch).toBeDefined();
    expect(doc.paths["/v1/comments/{id}"]?.delete).toBeDefined();
  });

  it("registers Moment & Comment DTO schemas", () => {
    const schemas = doc.components?.schemas ?? {};
    expect(schemas.CreateMomentDto).toBeDefined();
    expect(schemas.UpdateMomentDto).toBeDefined();
    expect(schemas.MomentResponseDto).toBeDefined();
    expect(schemas.MomentPageResponseDto).toBeDefined();
    expect(schemas.CreateCommentDto).toBeDefined();
    expect(schemas.UpdateCommentDto).toBeDefined();
    expect(schemas.CommentResponseDto).toBeDefined();
    expect(schemas.CommentPageResponseDto).toBeDefined();
  });
});
