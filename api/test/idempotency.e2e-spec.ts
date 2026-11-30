// W3-B5: "same key twice gives one record" for endpoints whose idempotency had no e2e test.
// The full audit table is docs/contracts/idempotency.md.
import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

const SECRET = "w3-b5-test-secret-at-least-32-bytes";
const notFound = { code: "NOT_FOUND", message: "Not found" };
const clientHeaders = {
  "X-Client-Platform": "android",
  "X-Client-Version": "2.0.0",
};

describe("Idempotency of location share commands", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let familyId: string;
  let ownerId: string;
  let outsiderId: string;
  const signer = new JwtService({ secret: SECRET });
  const previousSecret = process.env.JWT_SECRET;

  beforeAll(async () => {
    process.env.JWT_SECRET = SECRET;
    const module = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    useRealtimeAdapter(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
    prisma = app.get(PrismaService);
  });

  afterAll(async () => {
    if (app) await app.close();
    if (previousSecret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previousSecret;
  });

  beforeEach(async () => {
    [familyId, ownerId, outsiderId] = [1, 2, 3].map(() => crypto.randomUUID());
    await prisma.profile.createMany({
      data: [ownerId, outsiderId].map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "E2E profile",
      })),
    });
    await prisma.family.create({
      data: {
        id: familyId,
        name: "Idempotency family",
        family_members: { create: { user_id: ownerId, role: "OWNER" } },
      },
    });
  });

  afterEach(async () => {
    await prisma.family.deleteMany({ where: { id: familyId } });
    await prisma.profile.deleteMany({
      where: { id: { in: [ownerId, outsiderId] } },
    });
  });

  async function signFor(profileId: string) {
    const session = await prisma.authSession.create({
      data: {
        profile_id: profileId,
        expires_at: new Date(Date.now() + 60_000),
      },
    });
    return signer.signAsync(
      { sub: profileId, sid: session.id },
      { expiresIn: 60 }
    );
  }

  function post(path: string, token: string, body?: unknown) {
    return fetch(`${url}/v1${path}`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  function createShare(token: string, commandId: string, minutes = 30) {
    return post("/shares", token, {
      familyId,
      commandId,
      expiry: new Date(Date.now() + minutes * 60_000).toISOString(),
    });
  }

  const countShares = () =>
    prisma.locationShare.count({ where: { family_id: familyId } });

  it("returns one share for the same commandId sent twice, also concurrently", async () => {
    const owner = await signFor(ownerId);
    const commandId = crypto.randomUUID();

    const first = await createShare(owner, commandId);
    expect(first.status).toBe(201);
    const { id } = (await first.json()) as { id: string };

    // A later retry with a different expiry still replays the original share.
    const retry = await createShare(owner, commandId, 60);
    expect(retry.status).toBe(201);
    expect(await retry.json()).toMatchObject({ id, state: "ACTIVE" });
    expect(await countShares()).toBe(1);

    const racingKey = crypto.randomUUID();
    const racing = await Promise.all(
      Array.from({ length: 4 }, () => createShare(owner, racingKey))
    );
    expect(racing.map(({ status }) => status)).toEqual([201, 201, 201, 201]);
    const ids = await Promise.all(
      racing.map(
        async (response) => ((await response.json()) as { id: string }).id
      )
    );
    expect(new Set(ids).size).toBe(1);
    expect(await countShares()).toBe(2);
  });

  it("refuses another user's commandId without revealing or copying the share", async () => {
    const [owner, outsider] = await Promise.all(
      [ownerId, outsiderId].map(signFor)
    );
    const commandId = crypto.randomUUID();
    expect((await createShare(owner, commandId)).status).toBe(201);

    const reused = await createShare(outsider, commandId);
    expect(reused.status).toBe(404);
    expect(await reused.json()).toEqual(notFound);
    expect(
      await prisma.locationShare.count({ where: { command_id: commandId } })
    ).toBe(1);
  });

  it("stops a share once and answers 204 to every retry", async () => {
    const [owner, outsider] = await Promise.all(
      [ownerId, outsiderId].map(signFor)
    );
    const created = await createShare(owner, crypto.randomUUID());
    const { id } = (await created.json()) as { id: string };

    const denied = await post(`/shares/${id}/stop`, outsider);
    expect(denied.status).toBe(404);
    expect(await denied.json()).toEqual(notFound);

    const stops = await Promise.all([
      post(`/shares/${id}/stop`, owner),
      post(`/shares/${id}/stop`, owner),
    ]);
    expect(stops.map(({ status }) => status)).toEqual([204, 204]);
    const { revoked_at: revokedAt } =
      await prisma.locationShare.findUniqueOrThrow({ where: { id } });
    expect(revokedAt).not.toBeNull();

    expect((await post(`/shares/${id}/stop`, owner)).status).toBe(204);
    expect(
      await prisma.locationShare.findUniqueOrThrow({ where: { id } })
    ).toMatchObject({ state: "STOPPED", revoked_at: revokedAt });
  });
});
