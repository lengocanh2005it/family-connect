import {
  INestApplication,
  ValidationPipe,
  VersioningType,
} from "@nestjs/common";
import multipart from "@fastify/multipart";
import type { FastifyInstance } from "fastify";
import { MAX_MEDIA_BYTES } from "./modules/media/domain/image-type.js";
import { HttpExceptionFilter } from "./presentation/http-exception.filter.js";
import { MinAppVersionGuard } from "./presentation/min-app-version.guard.js";

// HTTP contract shared by main.ts and the e2e tests, so tests exercise the real setup.
export function configureApp(app: INestApplication): void {
  // Photo uploads (POST /v1/families/:id/media): one file part, capped at 10 MB.
  const fastify = app.getHttpAdapter().getInstance() as FastifyInstance;
  void fastify.register(multipart, {
    limits: { fileSize: MAX_MEDIA_BYTES, files: 1, fields: 5 },
  });

  // Business endpoints are served under /v1 (see docs/srs/06-api-versioning.md). /health is version-neutral.
  app.enableVersioning({ type: VersioningType.URI, defaultVersion: "1" });

  // Tolerant reader: strip unknown properties instead of rejecting, so newer clients keep working.
  app.useGlobalPipes(new ValidationPipe({ whitelist: true, transform: true }));
  app.useGlobalGuards(new MinAppVersionGuard());
  app.useGlobalFilters(new HttpExceptionFilter());
}
