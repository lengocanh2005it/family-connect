import { ValidationPipe, VersioningType } from "@nestjs/common";
import { NestFactory } from "@nestjs/core";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { DocumentBuilder, SwaggerModule } from "@nestjs/swagger";
import { AppModule } from "./app.module.js";
import { HttpExceptionFilter } from "./shared/http-exception.filter.js";

async function bootstrap() {
  const app = await NestFactory.create<NestFastifyApplication>(
    AppModule,
    new FastifyAdapter()
  );

  // Business endpoints are served under /v1 (see docs/srs/06-api-versioning.md). /health is version-neutral.
  app.enableVersioning({ type: VersioningType.URI, defaultVersion: "1" });

  // Tolerant reader: strip unknown properties instead of rejecting, so newer clients keep working.
  app.useGlobalPipes(new ValidationPipe({ whitelist: true, transform: true }));
  app.useGlobalFilters(new HttpExceptionFilter());

  const config = new DocumentBuilder()
    .setTitle("FamilyConnect API")
    .setVersion("0.1")
    .addBearerAuth()
    .build();
  SwaggerModule.setup("docs", app, SwaggerModule.createDocument(app, config));

  // 0.0.0.0 so emulator (10.0.2.2) and LAN phones can reach the API
  await app.listen(Number(process.env.PORT ?? 3000), "0.0.0.0");
}

bootstrap();
