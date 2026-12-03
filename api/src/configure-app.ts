import multipart from "@fastify/multipart";
import {
  INestApplication,
  ValidationPipe,
  VersioningType,
} from "@nestjs/common";
import type { NestFastifyApplication } from "@nestjs/platform-fastify";
import type { FastifyInstance } from "fastify";
import { MAX_MEDIA_SIZE_BYTES } from "./modules/moments/domain/media-format.js";
import { drainRejectedBodies } from "./presentation/drain-rejected-body.js";
import { HttpExceptionFilter } from "./presentation/http-exception.filter.js";
import { MinAppVersionGuard } from "./presentation/min-app-version.guard.js";

// HTTP contract shared by main.ts and the e2e tests, so tests exercise the real setup.
export function configureApp(app: INestApplication): void {
  // Business endpoints are served under /v1 (see docs/srs/06-api-versioning.md). /health is version-neutral.
  app.enableVersioning({ type: VersioningType.URI, defaultVersion: "1" });

  if ("register" in app && typeof app.register === "function") {
    void (app as NestFastifyApplication).register(multipart, {
      limits: {
        fileSize: MAX_MEDIA_SIZE_BYTES,
        files: 1,
      },
    });
  }

  // Tolerant reader: strip unknown properties instead of rejecting, so newer clients keep working.
  app.useGlobalPipes(new ValidationPipe({ whitelist: true, transform: true }));
  app.useGlobalGuards(new MinAppVersionGuard());
  app.useGlobalFilters(new HttpExceptionFilter());
  const fastify: FastifyInstance = app.getHttpAdapter().getInstance();
  drainRejectedBodies(fastify);
}
