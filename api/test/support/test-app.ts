import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test, type TestingModuleBuilder } from "@nestjs/testing";
import { AppModule } from "../../src/app.module.js";
import { configureApp } from "../../src/configure-app.js";
import { PrismaService } from "../../src/infrastructure/prisma/prisma.service.js";
import { useRealtimeAdapter } from "../../src/modules/realtime/realtime.setup.js";

/** Headers every versioned request needs to pass the minimum app version. */
export const clientHeaders = {
  "X-Client-Platform": "android",
  "X-Client-Version": "2.0.0",
} as const;

export interface TestApp {
  app: NestFastifyApplication;
  prisma: PrismaService;
  url: string;
  close(): Promise<void>;
}

export interface TestAppOptions {
  /** Override providers, for example a fixed `Clock`. */
  override?: (builder: TestingModuleBuilder) => TestingModuleBuilder;
  /** Environment for the app; restored on `close()`. */
  env?: Record<string, string>;
  /** The Fastify adapter to mount the app on, for hooks set before routes. */
  adapter?: FastifyAdapter;
}

/** Boots the full app on a random local port, as `main.ts` does. */
export async function startTestApp(
  options: TestAppOptions = {}
): Promise<TestApp> {
  const env = {
    JWT_SECRET: crypto.randomUUID(),
    MIN_SUPPORTED_APP_VERSION: clientHeaders["X-Client-Version"],
    ...options.env,
  };
  const previous = Object.fromEntries(
    Object.keys(env).map((key) => [key, process.env[key]])
  );
  Object.assign(process.env, env);

  const builder = Test.createTestingModule({ imports: [AppModule] });
  const module = await (options.override?.(builder) ?? builder).compile();
  const app = module.createNestApplication<NestFastifyApplication>(
    options.adapter ?? new FastifyAdapter()
  );
  configureApp(app);
  useRealtimeAdapter(app);
  await app.listen(0, "127.0.0.1");

  return {
    app,
    prisma: app.get(PrismaService),
    url: await app.getUrl(),
    async close() {
      await app.close();
      for (const [key, value] of Object.entries(previous)) {
        if (value === undefined) delete process.env[key];
        else process.env[key] = value;
      }
    },
  };
}
