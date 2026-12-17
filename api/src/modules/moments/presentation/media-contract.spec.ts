import { FastifyAdapter } from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { configureApp } from "../../../configure-app.js";
import { createApiDocument } from "../../../configure-swagger.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { ImageSanitizerPort } from "../application/image-sanitizer.port.js";
import { MediaStoragePort } from "../application/media-storage.port.js";
import { MediaRepository } from "../application/media.repository.js";
import { AttachmentAccessRegistry } from "../application/attachment-access.js";
import { GetMediaStreamUseCase } from "../application/get-media-stream.use-case.js";
import { UploadMediaUseCase } from "../application/upload-media.use-case.js";
import { MediaController } from "./media.controller.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";

describe("Media OpenAPI contract", () => {
  it("documents POST /v1/families/{id}/media and GET /v1/media/{id}", async () => {
    const module = await Test.createTestingModule({
      controllers: [MediaController],
      providers: [
        UploadMediaUseCase,
        GetMediaStreamUseCase,
        { provide: FamilyAccessPolicy, useValue: {} },
        { provide: ImageSanitizerPort, useValue: {} },
        { provide: MediaStoragePort, useValue: {} },
        { provide: MediaRepository, useValue: {} },
        { provide: AttachmentAccessRegistry, useValue: {} },
        { provide: IdGenerator, useValue: {} },
      ],
    })
      .overrideGuard(JwtAuthGuard)
      .useValue({ canActivate: () => true })
      .compile();

    const app = module.createNestApplication(new FastifyAdapter());
    configureApp(app);
    const doc = createApiDocument(app);

    const uploadPath = doc.paths["/v1/families/{id}/media"]?.post;
    expect(uploadPath).toBeDefined();
    const requestBody = uploadPath?.requestBody;
    expect(
      requestBody &&
        "content" in requestBody &&
        requestBody.content["multipart/form-data"]
    ).toBeDefined();
    expect(Object.keys(uploadPath?.responses ?? {})).toEqual(
      expect.arrayContaining(["201", "400", "401", "404", "413"])
    );

    const streamPath = doc.paths["/v1/media/{id}"]?.get;
    expect(streamPath).toBeDefined();
    expect(Object.keys(streamPath?.responses ?? {})).toEqual(
      expect.arrayContaining(["200", "400", "401", "404"])
    );

    await app.close();
  });
});
