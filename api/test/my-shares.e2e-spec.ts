import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { configureApp } from "../src/configure-app.js";
import { createApiDocument } from "../src/configure-swagger.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

const SECRET = "w3-h4-my-shares-secret";
const MINUTE = 60_000;
const clientHeaders = {
  "X-Client-Platform": "android",
  "X-Client-Version": "2.0.0",
};

// W3-H4 / T11: GET /v1/shares?owner=me&active=true lets the app reconcile its
// saved share with the server after sign-in or a restart.
describe("GET /v1/shares?owner=me&active=true (PostgreSQL)", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let ids: {
    familyId: string;
    otherFamilyId: string;
    ownerId: string;
    memberId: string;
    outsiderId: string;
  };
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
    ids = {
      familyId: crypto.randomUUID(),
      otherFamilyId: crypto.randomUUID(),
      ownerId: crypto.randomUUID(),
      memberId: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
    };
    const profiles = [ids.ownerId, ids.memberId, ids.outsiderId];
    await prisma.profile.createMany({
      data: profiles.map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "E2E profile",
      })),
    });
    await prisma.family.createMany({
      data: [
        { id: ids.familyId, name: "Test family" },
        { id: ids.otherFamilyId, name: "Other family" },
      ],
    });
    await prisma.familyMember.createMany({
      data: [
        { family_id: ids.familyId, user_id: ids.ownerId, role: "OWNER" },
        { family_id: ids.familyId, user_id: ids.memberId, role: "MEMBER" },
        {
          family_id: ids.otherFamilyId,
          user_id: ids.outsiderId,
          role: "OWNER",
        },
      ],
    });
  });

  afterEach(async () => {
    await prisma.family.deleteMany({
      where: { id: { in: [ids.familyId, ids.otherFamilyId] } },
    });
    await prisma.profile.deleteMany({
      where: { id: { in: [ids.ownerId, ids.memberId, ids.outsiderId] } },
    });
  });

  async function signFor(profileId: string) {
    const session = await prisma.authSession.create({
      data: {
        profile_id: profileId,
        expires_at: new Date(Date.now() + MINUTE),
      },
    });
    return signer.signAsync(
      { sub: profileId, sid: session.id },
      { expiresIn: 60 }
    );
  }

  function listMine(token?: string, query = "?owner=me&active=true") {
    const headers = new Headers(clientHeaders);
    if (token) headers.set("Authorization", `Bearer ${token}`);
    return fetch(`${url}/v1/shares${query}`, { headers });
  }

  function seedShare(data: {
    owner: string;
    family?: string;
    expiresInMs?: number;
    state?: "ACTIVE" | "STOPPED" | "EXPIRED";
    startedMinutesAgo?: number;
    recipients?: string[];
  }) {
    const now = Date.now();
    return prisma.locationShare.create({
      data: {
        owner_user_id: data.owner,
        family_id: data.family ?? ids.familyId,
        command_id: crypto.randomUUID(),
        state: data.state ?? "ACTIVE",
        revoked_at: data.state === "STOPPED" ? new Date(now) : null,
        started_at: new Date(now - (data.startedMinutesAgo ?? 0) * MINUTE),
        expires_at: new Date(now + (data.expiresInMs ?? 30 * MINUTE)),
        visibility_mode: data.recipients ? "RECIPIENTS" : "FAMILY",
        recipients: data.recipients
          ? {
              create: data.recipients.map((id) => ({ recipient_user_id: id })),
            }
          : undefined,
      },
    });
  }

  it("lists only the caller's running shares, newest first, with recipients", async () => {
    const older = await seedShare({
      owner: ids.ownerId,
      startedMinutesAgo: 20,
    });
    const newer = await seedShare({
      owner: ids.ownerId,
      startedMinutesAgo: 5,
      recipients: [ids.memberId],
    });
    await seedShare({ owner: ids.ownerId, state: "STOPPED" });
    await seedShare({ owner: ids.ownerId, state: "EXPIRED" });
    await seedShare({ owner: ids.ownerId, expiresInMs: -MINUTE }); // T15: past expiry, never marked
    await seedShare({ owner: ids.memberId }); // same family, other owner

    const response = await listMine(await signFor(ids.ownerId));

    expect(response.status).toBe(200);
    const body = (await response.json()) as {
      shares: Record<string, unknown>[];
    };
    expect(body.shares.map((s) => s.id)).toEqual([newer.id, older.id]);
    expect(body.shares[0]).toEqual({
      id: newer.id,
      familyId: ids.familyId,
      ownerUserId: ids.ownerId,
      state: "ACTIVE",
      visibilityMode: "RECIPIENTS",
      startedAt: newer.started_at.toISOString(),
      expiresAt: newer.expires_at.toISOString(),
      revokedAt: null,
      recipients: [ids.memberId],
    });
  });

  it("drops a share once it is stopped (T11: a new login sees nothing to resume)", async () => {
    const share = await seedShare({ owner: ids.ownerId });
    const token = await signFor(ids.ownerId);
    expect(
      ((await (await listMine(token)).json()) as { shares: unknown[] }).shares
    ).toHaveLength(1);

    const stop = await fetch(`${url}/v1/shares/${share.id}/stop`, {
      method: "POST",
      headers: { ...clientHeaders, Authorization: `Bearer ${token}` },
    });
    expect(stop.ok).toBe(true);

    const newDevice = await signFor(ids.ownerId);
    expect(await (await listMine(newDevice)).json()).toEqual({ shares: [] });
  });

  it("never shows another family's or another member's shares (outsider)", async () => {
    await seedShare({ owner: ids.ownerId });
    await seedShare({ owner: ids.memberId });

    const outsider = await listMine(await signFor(ids.outsiderId));
    expect(outsider.status).toBe(200);
    expect(await outsider.json()).toEqual({ shares: [] });
    const member = await listMine(await signFor(ids.memberId));
    const shares = (
      (await member.json()) as { shares: { ownerUserId: string }[] }
    ).shares;
    expect(shares.map((s) => s.ownerUserId)).toEqual([ids.memberId]);
  });

  it("requires a token and the supported filters", async () => {
    expect((await listMine()).status).toBe(401);
    const token = await signFor(ids.ownerId);
    for (const query of [
      "",
      "?owner=me",
      "?active=true",
      `?owner=${ids.memberId}&active=true`,
      "?owner=me&active=false",
    ]) {
      const response = await listMine(token, query);
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        code: "VALIDATION_FAILED",
        message: "Validation failed",
      });
    }
  });

  it("publishes the operation in Swagger", () => {
    const document = createApiDocument(app);
    const operation = document.paths["/v1/shares"]?.get;
    expect(operation).toBeDefined();
    expect(operation?.parameters).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ name: "owner", in: "query", required: true }),
        expect.objectContaining({
          name: "active",
          in: "query",
          required: true,
        }),
      ])
    );
    expect(Object.keys(operation?.responses ?? {}).sort()).toEqual(
      expect.arrayContaining(["200", "400", "401"])
    );
  });
});
