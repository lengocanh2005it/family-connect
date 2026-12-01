import { NestFactory } from "@nestjs/core";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { SwaggerModule } from "@nestjs/swagger";
import { AppModule } from "./app.module.js";
import { configureApp } from "./configure-app.js";
import { createPublishedApiDocument } from "./configure-swagger.js";
import { requireEnv } from "./infrastructure/config/require-env.js";
import { parseTrustProxy } from "./presentation/rate-limit/rate-limit.config.js";
import { useRealtimeAdapter } from "./modules/realtime/realtime.setup.js";

async function bootstrap() {
  requireEnv("DATABASE_URL");

  const app = await NestFactory.create<NestFastifyApplication>(
    AppModule,
    // Rate limits key on the client IP; X-Forwarded-For counts only from TRUST_PROXY (api/.env.example).
    new FastifyAdapter({ trustProxy: parseTrustProxy(process.env.TRUST_PROXY) })
  );

  configureApp(app);

  // WebSocket hints at /v1/realtime; the JWT is checked during the handshake.
  useRealtimeAdapter(app);

  // Includes contract-only modules whose routes are not mounted yet.
  SwaggerModule.setup("docs", app, await createPublishedApiDocument(app));

  // 0.0.0.0 so emulator (10.0.2.2) and LAN phones can reach the API
  await app.listen(Number(process.env.PORT ?? 3000), "0.0.0.0");
}

bootstrap();
