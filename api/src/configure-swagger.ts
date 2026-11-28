import type { INestApplication } from "@nestjs/common";
import { DocumentBuilder, SwaggerModule } from "@nestjs/swagger";

export function createApiDocument(app: INestApplication) {
  const config = new DocumentBuilder()
    .setTitle("FamilyConnect API")
    .setVersion("0.1")
    .addBearerAuth()
    .addTag("auth", "Profile registration and Auth Sessions.")
    .build();
  return SwaggerModule.createDocument(app, config);
}
