import type { INestApplication } from "@nestjs/common";
import { NestFactory } from "@nestjs/core";
import { FastifyAdapter } from "@nestjs/platform-fastify";
import {
  DocumentBuilder,
  SwaggerModule,
  type OpenAPIObject,
} from "@nestjs/swagger";
import { configureApp } from "./configure-app.js";
import { ChatModule } from "./modules/chat/chat.module.js";

/**
 * Modules whose contract is agreed but whose handlers are not mounted yet,
 * because their access checks do not exist. Remove a module from this list in
 * the PR that imports it into `AppModule` (ChatModule: W1-B5).
 */
const CONTRACT_ONLY_MODULES = [ChatModule];

function documentConfig() {
  return new DocumentBuilder()
    .setTitle("FamilyConnect API")
    .setVersion("0.1")
    .addBearerAuth()
    .addTag("auth", "Profile registration and Auth Sessions.")
    .build();
}

export function createApiDocument(app: INestApplication) {
  return SwaggerModule.createDocument(app, documentConfig());
}

/**
 * The document served at `/docs`: the running app plus the contract-only
 * modules. Their documents come from a separate app that is never initialised
 * or listening, so no route is reachable.
 */
export async function createPublishedApiDocument(
  app: INestApplication
): Promise<OpenAPIObject> {
  const document = createApiDocument(app);
  for (const module of CONTRACT_ONLY_MODULES) {
    const contractApp = await NestFactory.create(module, new FastifyAdapter(), {
      logger: false,
    });
    try {
      configureApp(contractApp);
      mergeDocument(document, createApiDocument(contractApp));
    } finally {
      await contractApp.close();
    }
  }
  return document;
}

function mergeDocument(target: OpenAPIObject, source: OpenAPIObject) {
  // The running app wins if a path is already mounted for real.
  target.paths = { ...source.paths, ...target.paths };
  target.components = {
    ...target.components,
    schemas: {
      ...source.components?.schemas,
      ...target.components?.schemas,
    },
  };
  const tags = new Map(
    [...(source.tags ?? []), ...(target.tags ?? [])].map((tag) => [
      tag.name,
      tag,
    ])
  );
  target.tags = [...tags.values()];
}
