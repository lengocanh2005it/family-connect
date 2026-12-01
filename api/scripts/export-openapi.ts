// Writes the OpenAPI document of the real AppModule to a JSON file, for the
// oasdiff breaking-change check in CI (docs/contracts/api-compatibility.md).
// Usage: bun run openapi:export [output-path]   (default: openapi.json)
//
// It builds the Nest app without calling init() or listen(), so no module
// lifecycle hook runs and Prisma never connects: no database is needed.
import { NestFactory } from "@nestjs/core";
import { FastifyAdapter } from "@nestjs/platform-fastify";
import { writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { createApiDocument } from "../src/configure-swagger.js";

// Sort object keys recursively so the file only changes when the contract does.
// Arrays keep their order: in OpenAPI, order can carry meaning.
function sortKeys(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(sortKeys);
  if (value === null || typeof value !== "object") return value;
  return Object.fromEntries(
    Object.keys(value)
      .sort()
      .map((key) => [key, sortKeys((value as Record<string, unknown>)[key])])
  );
}

async function exportOpenApi(outputPath: string) {
  // The JWT module needs a secret to be constructed. Nothing is signed here,
  // so a placeholder is enough; a real secret from the environment is not needed.
  process.env.JWT_SECRET ??= "openapi-export-placeholder-at-least-32-bytes";
  const app = await NestFactory.create(AppModule, new FastifyAdapter(), {
    logger: ["error", "warn"],
  });
  configureApp(app);
  const document = createApiDocument(app);
  writeFileSync(outputPath, `${JSON.stringify(sortKeys(document), null, 2)}\n`);
  await app.close();
  console.log(`OpenAPI written to ${outputPath}`);
}

exportOpenApi(resolve(process.argv[2] ?? "openapi.json")).catch((error) => {
  console.error(error);
  process.exit(1);
});
