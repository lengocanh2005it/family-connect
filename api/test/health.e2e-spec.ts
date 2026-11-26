import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

describe("GET /health", () => {
  let app: NestFastifyApplication;
  let url: string;

  beforeAll(async () => {
    const mod = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = mod.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    useRealtimeAdapter(app);
    // real listener + fetch: fastify's app.inject pulls an ESM-only dep that Jest can't load
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
  });

  afterAll(() => app.close());

  it("returns ok", async () => {
    const res = await fetch(`${url}/health`);
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ status: "ok" });
  });
});
