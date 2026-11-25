import {
  INestApplication,
  ValidationPipe,
  VersioningType,
} from "@nestjs/common";
import { HttpExceptionFilter } from "./shared/http-exception.filter.js";

// HTTP contract shared by main.ts and the e2e tests, so tests exercise the real setup.
export function configureApp(app: INestApplication): void {
  // Business endpoints are served under /v1 (see docs/srs/06-api-versioning.md). /health is version-neutral.
  app.enableVersioning({ type: VersioningType.URI, defaultVersion: "1" });

  // Tolerant reader: strip unknown properties instead of rejecting, so newer clients keep working.
  app.useGlobalPipes(new ValidationPipe({ whitelist: true, transform: true }));
  app.useGlobalFilters(new HttpExceptionFilter());
}
