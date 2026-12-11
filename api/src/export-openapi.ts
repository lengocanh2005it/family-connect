import { writeFile } from "node:fs/promises";
import { NestFactory } from "@nestjs/core";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { AppModule } from "./app.module.js";
import { configureApp } from "./configure-app.js";
import { createPublishedApiDocument } from "./configure-swagger.js";

/**
 * Writes the document served at `/docs` to a JSON file, for the `oasdiff`
 * check in CI. The app is created but never initialised or listening, so no
 * database connection is opened. `JWT_SECRET` must be set (any dummy value).
 *
 * Usage: node dist/export-openapi.js <output.json>
 */
async function exportOpenApi(outputPath: string) {
  const app = await NestFactory.create<NestFastifyApplication>(
    AppModule,
    new FastifyAdapter(),
    { logger: false }
  );
  try {
    configureApp(app);
    const document = await createPublishedApiDocument(app);
    await writeFile(outputPath, `${JSON.stringify(document, null, 2)}\n`);
  } finally {
    await app.close();
  }
}

const outputPath = process.argv[2];
if (!outputPath) {
  console.error("Usage: node dist/export-openapi.js <output.json>");
  process.exit(2);
}
await exportOpenApi(outputPath);
