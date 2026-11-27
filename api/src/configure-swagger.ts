import type { INestApplication } from "@nestjs/common";
import { DocumentBuilder, SwaggerModule } from "@nestjs/swagger";
import {
  authOpenApiModels,
  authOpenApiPaths,
} from "./modules/auth/presentation/auth.openapi.js";

export function createApiDocument(app: INestApplication) {
  const config = new DocumentBuilder()
    .setTitle("FamilyConnect API")
    .setVersion("0.1")
    .addBearerAuth()
    .addTag("auth", "Android Auth contract. Handlers follow in W1-N4.")
    .build();
  const document = SwaggerModule.createDocument(app, config, {
    extraModels: authOpenApiModels,
  });
  // shortcut: these paths document the contract until W1-N4 adds the Auth controllers.
  document.paths = { ...authOpenApiPaths, ...document.paths };
  return document;
}
