import { NestFactory } from "@nestjs/core";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { DocumentBuilder, SwaggerModule } from "@nestjs/swagger";
import { AppModule } from "./app.module.js";
import { configureApp } from "./configure-app.js";
import { requireEnv } from "./infrastructure/config/require-env.js";

async function bootstrap() {
  requireEnv("DATABASE_URL");

  const app = await NestFactory.create<NestFastifyApplication>(
    AppModule,
    new FastifyAdapter()
  );

  configureApp(app);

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
