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
import { createApiDocument } from "../src/configure-swagger.js";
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
  const previousOwnerScoped = process.env.OWNER_SCOPED_COMMAND_IDS;

  beforeAll(async () => {
    process.env.JWT_SECRET = SECRET;
    process.env.OWNER_SCOPED_COMMAND_IDS = "true";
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
    if (previousOwnerScoped === undefined)
      delete process.env.OWNER_SCOPED_COMMAND_IDS;
    else process.env.OWNER_SCOPED_COMMAND_IDS = previousOwnerScoped;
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

  // One expiry per test, so concurrent retries send identical bodies.
  let expiry: string;
  beforeEach(() => {
    expiry = new Date(Date.now() + 30 * 60_000).toISOString();
  });

  function createShare(
    token: string,
    commandId: string,
    change: Record<string, unknown> = {}
  ) {
    return post("/shares", token, { familyId, commandId, expiry, ...change });
  }

  const countShares = () =>
    prisma.locationShare.count({ where: { family_id: familyId } });

  it("replays a legacy row while the expand migration is in progress", async () => {
    const owner = await signFor(ownerId);
    const commandId = crypto.randomUUID();
    const legacy = await prisma.locationShare.create({
      data: {
        family_id: familyId,
        owner_user_id: ownerId,
        command_id: commandId,
        owner_command_id: null,
        expires_at: new Date(expiry),
      },
    });

    const replay = await createShare(owner, commandId);
    expect(replay.status).toBe(201);
    expect(await replay.json()).toMatchObject({ id: legacy.id });
  });

  it("keeps the previous server lookup and insert shape usable during the expand window", async () => {
    const commandId = crypto.randomUUID();
    const legacy = await prisma.locationShare.create({
      data: {
        family_id: familyId,
        owner_user_id: ownerId,
        command_id: commandId,
        owner_command_id: null,
        expires_at: new Date(expiry),
      },
    });

    // The previous server only knows the globally unique command_id column.
    const replay = await prisma.locationShare.findUnique({
      where: { command_id: commandId },
    });
    expect(replay).toMatchObject({ id: legacy.id, command_id: commandId });

    await expect(
      prisma.locationShare.create({
        data: {
          family_id: familyId,
          owner_user_id: outsiderId,
          command_id: commandId,
          owner_command_id: null,
          expires_at: new Date(expiry),
        },
      })
    ).rejects.toMatchObject({ code: "P2002" });
  });

  it("returns one share for the same commandId sent twice, also concurrently", async () => {
    const owner = await signFor(ownerId);
    const commandId = crypto.randomUUID();

    const first = await createShare(owner, commandId);
    expect(first.status).toBe(201);
    const original: unknown = await first.json();

    // A later retry with the same body replays the original share.
    const retry = await createShare(owner, commandId);
    expect(retry.status).toBe(201);
    expect(await retry.json()).toEqual(original);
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

  it.each([
    ["familyId", () => ({ familyId: crypto.randomUUID() })],
    [
      "expiry",
      () => ({ expiry: new Date(Date.now() + 60 * 60_000).toISOString() }),
    ],
    ["recipients", () => ({ recipients: [ownerId] })],
  ])(
    "answers 409 COMMAND_ID_CONFLICT when the same commandId comes with a changed %s",
    async (_field, change) => {
      const owner = await signFor(ownerId);
      const commandId = crypto.randomUUID();
      expect((await createShare(owner, commandId)).status).toBe(201);
      const stored = await prisma.locationShare.findFirstOrThrow({
        where: { command_id: commandId },
      });

      const conflict = await createShare(owner, commandId, change());
      expect(conflict.status).toBe(409);
      expect(await conflict.json()).toEqual({
        code: "COMMAND_ID_CONFLICT",
        message: "Command ID was used with a different request",
      });
      expect(
        await prisma.locationShare.findFirstOrThrow({
          where: { command_id: commandId },
        })
      ).toEqual(stored);
      expect(await countShares()).toBe(1);
    }
  );

  it("answers the outsider 404 to a replay after the caller lost membership", async () => {
    const owner = await signFor(ownerId);
    const commandId = crypto.randomUUID();
    expect((await createShare(owner, commandId)).status).toBe(201);
    await prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: ownerId } },
      data: { status: "INACTIVE" },
    });

    // Membership is checked before the body is compared.
    for (const change of [{}, { familyId: crypto.randomUUID() }]) {
      const replay = await createShare(owner, commandId, change);
      expect(replay.status).toBe(404);
      expect(await replay.json()).toEqual(notFound);
    }
  });

  it("documents the replay conflict and the stop ID validation in Swagger", () => {
    const { paths } = createApiDocument(app);
    expect(paths["/v1/shares"]?.post?.responses).toHaveProperty("409");
    expect(paths["/v1/shares/{id}/stop"]?.post?.responses).toHaveProperty(
      "400"
    );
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

  it("does not let another member block the caller's commandId", async () => {
    await prisma.familyMember.create({
      data: { family_id: familyId, user_id: outsiderId, role: "MEMBER" },
    });
    const [owner, other] = await Promise.all(
      [ownerId, outsiderId].map(signFor)
    );
    const commandId = crypto.randomUUID();
    // The other member takes the key first (guessed or leaked).
    expect((await createShare(other, commandId)).status).toBe(201);

    const mine = await createShare(owner, commandId);
    expect(mine.status).toBe(201);
    expect(await mine.json()).toMatchObject({ ownerUserId: ownerId });
    expect(await countShares()).toBe(2);

    const rows = await prisma.locationShare.findMany({
      select: {
        owner_user_id: true,
        command_id: true,
        owner_command_id: true,
      },
      orderBy: { owner_user_id: "asc" },
    });
    expect(rows).toHaveLength(2);
    expect(rows.map((row) => row.owner_command_id)).toEqual([
      commandId,
      commandId,
    ]);
    expect(new Set(rows.map((row) => row.command_id)).size).toBe(2);
  });

  it("answers 400 VALIDATION_FAILED to a client time without a zone", async () => {
    const owner = await signFor(ownerId);
    const noZone = expiry.replace("Z", "");
    const refused = await createShare(owner, crypto.randomUUID(), {
      expiry: noZone,
    });
    expect(refused.status).toBe(400);
    expect(await refused.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Validation failed",
    });
    expect(await countShares()).toBe(0);

    const created = await createShare(owner, crypto.randomUUID());
    const { id } = (await created.json()) as { id: string };
    const sample = await fetch(`${url}/v1/shares/${id}/location`, {
      method: "PUT",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${owner}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        sampleId: crypto.randomUUID(),
        lat: 10.77,
        lon: 106.7,
        accuracy: 5,
        capturedAt: new Date().toISOString().replace("Z", ""),
        seq: 1,
      }),
    });
    expect(sample.status).toBe(400);
    expect(await prisma.locationSample.count({ where: { share_id: id } })).toBe(
      0
    );

    const { components } = createApiDocument(app);
    const schemas = components?.schemas as Record<
      string,
      { properties: Record<string, { pattern?: string }> }
    >;
    expect(schemas.CreateShareDto.properties.expiry.pattern).toBeDefined();
    expect(
      schemas.PublishLocationDto.properties.capturedAt.pattern
    ).toBeDefined();
  });

  it("answers 400 to an oversized commandId instead of 500", async () => {
    const owner = await signFor(ownerId);

    const res = await createShare(
      owner,
      Array.from({ length: 100 }, () => crypto.randomUUID()).join("")
    );

    expect(res.status).toBe(400);
    expect(await countShares()).toBe(0);
  });

  it("refuses publish and stop from an owner who is no longer an active member", async () => {
    const owner = await signFor(ownerId);
    const created = await createShare(owner, crypto.randomUUID());
    const { id } = (await created.json()) as { id: string };
    await prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: ownerId } },
      data: { status: "INACTIVE" },
    });

    // Share ownership alone is not enough: a removed member is an outsider.
    const published = await fetch(`${url}/v1/shares/${id}/location`, {
      method: "PUT",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${owner}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        sampleId: crypto.randomUUID(),
        lat: 10.77,
        lon: 106.7,
        accuracy: 5,
        capturedAt: new Date().toISOString(),
        seq: 1,
      }),
    });
    expect(published.status).toBe(404);
    expect(await published.json()).toEqual(notFound);
    expect(await prisma.locationSample.count({ where: { share_id: id } })).toBe(
      0
    );

    const stopped = await post(`/shares/${id}/stop`, owner);
    expect(stopped.status).toBe(404);
    expect(await stopped.json()).toEqual(notFound);
    expect(
      await prisma.locationShare.findFirstOrThrow({ where: { id } })
    ).toMatchObject({ state: "ACTIVE", revoked_at: null });
  });

  it("stops a share once and answers 204 to every retry", async () => {
    const [owner, outsider] = await Promise.all(
      [ownerId, outsiderId].map(signFor)
    );
    const created = await createShare(owner, crypto.randomUUID());
    const { id } = (await created.json()) as { id: string };

    const malformed = await post("/shares/not-a-uuid/stop", owner);
    expect(malformed.status).toBe(400);
    expect(await malformed.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Validation failed",
    });

    const denied = await post(`/shares/${id}/stop`, outsider);
    expect(denied.status).toBe(404);
    expect(await denied.json()).toEqual(notFound);

    const stops = await Promise.all([
      post(`/shares/${id}/stop`, owner),
      post(`/shares/${id}/stop`, owner),
    ]);
    expect(stops.map(({ status }) => status)).toEqual([204, 204]);
    const { revoked_at: revokedAt } =
      await prisma.locationShare.findFirstOrThrow({ where: { id } });
    expect(revokedAt).not.toBeNull();

    expect((await post(`/shares/${id}/stop`, owner)).status).toBe(204);
    expect(
      await prisma.locationShare.findFirstOrThrow({ where: { id } })
    ).toMatchObject({ state: "STOPPED", revoked_at: revokedAt });
  });
});
