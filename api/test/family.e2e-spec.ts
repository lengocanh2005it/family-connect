import { createHash } from "node:crypto";
import { setTimeout as delay } from "node:timers/promises";
import { jest } from "@jest/globals";
import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { DocumentBuilder, SwaggerModule } from "@nestjs/swagger";
import { Test } from "@nestjs/testing";
import type { Prisma } from "@prisma/client";
import { AppModule } from "../src/app.module.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { configureApp } from "../src/configure-app.js";
import { createApiDocument } from "../src/configure-swagger.js";
import { FamilyModule } from "../src/modules/family/family.module.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";
import { Clock } from "../src/shared/clock.js";

const SECRET = "w1-n5-test-secret";
const notFound = { code: "NOT_FOUND", message: "Not found" };

describe("Family API with PostgreSQL", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let fixture: {
    familyId: string;
    otherFamilyId: string;
    ownerId: string;
    memberId: string;
    outsiderId: string;
  };
  const signer = new JwtService({ secret: SECRET });
  const previousSecret = process.env.JWT_SECRET;
  const previousMinimum = process.env.MIN_SUPPORTED_APP_VERSION;
  const clientHeaders = {
    "X-Client-Platform": "android",
    "X-Client-Version": "2.0.0",
  };

  beforeAll(async () => {
    process.env.JWT_SECRET = SECRET;
    process.env.MIN_SUPPORTED_APP_VERSION = "2.0.0";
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
    if (previousMinimum === undefined)
      delete process.env.MIN_SUPPORTED_APP_VERSION;
    else process.env.MIN_SUPPORTED_APP_VERSION = previousMinimum;
  });

  beforeEach(async () => {
    fixture = {
      familyId: crypto.randomUUID(),
      otherFamilyId: crypto.randomUUID(),
      ownerId: crypto.randomUUID(),
      memberId: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
    };
    const profiles = [fixture.ownerId, fixture.memberId, fixture.outsiderId];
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
        { id: fixture.familyId, name: "Test family" },
        { id: fixture.otherFamilyId, name: "Other family" },
      ],
    });
    await prisma.familyMember.createMany({
      data: [
        {
          family_id: fixture.familyId,
          user_id: fixture.ownerId,
          role: "OWNER",
        },
        {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
          role: "MEMBER",
        },
        {
          family_id: fixture.otherFamilyId,
          user_id: fixture.outsiderId,
          role: "OWNER",
        },
      ],
    });
  });

  afterEach(async () => {
    await prisma.family.deleteMany({
      where: {
        OR: [
          { id: { in: [fixture.familyId, fixture.otherFamilyId] } },
          {
            create_requests: {
              some: {
                profile_id: {
                  in: [fixture.ownerId, fixture.memberId, fixture.outsiderId],
                },
              },
            },
          },
        ],
      },
    });
    await prisma.profile.deleteMany({
      where: {
        id: {
          in: [fixture.ownerId, fixture.memberId, fixture.outsiderId],
        },
      },
    });
  });

  function getFamily(familyId: string, token?: string) {
    return getFamilies(`/${familyId}`, token);
  }

  function getFamilies(path: string, token?: string, version = "2.0.0") {
    const headers = new Headers({
      ...clientHeaders,
      "X-Client-Version": version,
    });
    if (token) headers.set("Authorization", `Bearer ${token}`);
    return fetch(`${url}/v1/families${path}`, { headers });
  }

  function memberStatus(token: string, method: string, body?: unknown) {
    return fetch(`${url}/v1/families/${fixture.familyId}/members/me/status`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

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

  function createFamily(token: string, requestId: string, name: string) {
    return fetch(`${url}/v1/families`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ requestId, name }),
    });
  }

  function seedLocationShare() {
    return prisma.locationShare.create({
      data: {
        owner_user_id: fixture.ownerId,
        family_id: fixture.familyId,
        command_id: crypto.randomUUID(),
        expires_at: new Date(Date.now() + 60_000),
      },
    });
  }

  function publishLocation(
    shareId: string,
    auth: string,
    seq: number,
    sampleId = crypto.randomUUID()
  ) {
    return fetch(`${url}/v1/shares/${shareId}/location`, {
      method: "PUT",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${auth}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        sampleId,
        seq,
        lat: 1,
        lon: 2,
        accuracy: 120,
        batteryPct: 75,
        capturedAt: new Date().toISOString(),
      }),
    });
  }

  it("accepts the first location sequence zero and refuses an outsider's upload", async () => {
    const share = await seedLocationShare();
    const owner = await signFor(fixture.ownerId);
    const outsider = await signFor(fixture.outsiderId);
    const unauthorized = await publishLocation(share.id, outsider, 0);
    expect(unauthorized.status).toBe(404);
    expect(await unauthorized.json()).toEqual(notFound);
    expect((await publishLocation(share.id, owner, 0)).status).toBe(204);
    expect((await publishLocation(share.id, owner, 0)).status).toBe(204);
    expect(
      await prisma.locationSample.count({
        where: { share_id: share.id, seq: 0 },
      })
    ).toBe(1);
  });

  it.each([true, false])(
    "stores one sample under concurrent uploads with same client ID = %s",
    async (sameId) => {
      const share = await seedLocationShare();
      const owner = await signFor(fixture.ownerId);
      const sampleId = crypto.randomUUID();
      const responses = await Promise.all(
        Array.from({ length: 4 }, () =>
          publishLocation(share.id, owner, 2, sameId ? sampleId : undefined)
        )
      );
      expect(responses.map(({ status }) => status)).toEqual([
        204, 204, 204, 204,
      ]);
      expect(
        await prisma.locationSample.count({ where: { share_id: share.id } })
      ).toBe(1);

      const next = await Promise.all([
        publishLocation(share.id, owner, 4),
        publishLocation(share.id, owner, 3),
      ]);
      expect(next.map(({ status }) => status)).toEqual([204, 204]);
      expect(
        await prisma.locationShare.findUnique({
          where: { id: share.id },
          select: { last_seq: true },
        })
      ).toEqual({ last_seq: 4 });
    }
  );

  it("withholds location fields after the share expires and refuses outsider reads", async () => {
    const share = await seedLocationShare();
    const owner = await signFor(fixture.ownerId);
    const member = await signFor(fixture.memberId);
    const outsider = await signFor(fixture.outsiderId);
    const path = `/${fixture.familyId}/locations`;
    expect((await publishLocation(share.id, owner, 1)).status).toBe(204);
    const unauthorized = await getFamilies(path, outsider);
    expect(unauthorized.status).toBe(404);
    expect(await unauthorized.json()).toEqual(notFound);
    const active = await getFamilies(path, member);
    expect(active.status).toBe(200);
    expect(await active.json()).toMatchObject({
      members: [{ lat: 1, lon: 2, freshness: "FRESH" }],
    });

    await prisma.locationShare.update({
      where: { id: share.id },
      data: { expires_at: new Date(0) },
    });
    const expired = await getFamilies(path, member);
    expect(expired.status).toBe(200);
    expect(await expired.json()).toMatchObject({
      members: [
        {
          freshness: "SHARING_OFF",
          lat: null,
          lon: null,
          accuracy: null,
          capturedAt: null,
          receivedAt: null,
          batteryPct: null,
          accuracyLow: false,
        },
      ],
    });
  });

  function createInvite(familyId: string, token?: string, body?: unknown) {
    const headers = new Headers(clientHeaders);
    if (token) headers.set("Authorization", `Bearer ${token}`);
    if (body !== undefined) headers.set("Content-Type", "application/json");
    return fetch(`${url}/v1/families/${familyId}/invites`, {
      method: "POST",
      headers,
      body: JSON.stringify(body),
    });
  }

  function listInvites(familyId: string, token?: string) {
    const headers = new Headers(clientHeaders);
    if (token) headers.set("Authorization", `Bearer ${token}`);
    return fetch(`${url}/v1/families/${familyId}/invites`, { headers });
  }

  function revokeInvite(familyId: string, inviteId: string, token?: string) {
    const headers = new Headers(clientHeaders);
    if (token) headers.set("Authorization", `Bearer ${token}`);
    return fetch(`${url}/v1/families/${familyId}/invites/${inviteId}/revoke`, {
      method: "POST",
      headers,
    });
  }

  async function seedInvite(
    overrides: {
      familyId?: string;
      expiresAt?: Date;
      usedAt?: Date | null;
      revokedAt?: Date | null;
      claimedBy?: string | null;
      createdAt?: Date;
    } = {}
  ) {
    return prisma.familyInvite.create({
      data: {
        family_id: overrides.familyId ?? fixture.familyId,
        created_by: fixture.ownerId,
        token_hash: `seed-${crypto.randomUUID()}`,
        expires_at: overrides.expiresAt ?? new Date("2099-01-01T00:00:00.000Z"),
        used_at: overrides.usedAt ?? null,
        revoked_at: overrides.revokedAt ?? null,
        claimed_by: overrides.claimedBy ?? null,
        ...(overrides.createdAt ? { created_at: overrides.createdAt } : {}),
      },
    });
  }

  function claimInvite(auth: string, token: string) {
    return fetch(`${url}/v1/invites/claim`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${auth}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ token }),
    });
  }

  async function waitForBlockedClaims(
    tx: Prisma.TransactionClient,
    count: number
  ) {
    for (let attempt = 0; attempt < 100; attempt++) {
      const [waiters] = await tx.$queryRaw<{ count: number }[]>`
        WITH RECURSIVE blocked(pid) AS (
          SELECT pg_backend_pid()
          UNION
          SELECT waiting.pid
          FROM blocked
          JOIN (SELECT DISTINCT pid FROM pg_locks WHERE NOT granted) AS waiting
            ON blocked.pid = ANY(pg_blocking_pids(waiting.pid))
        )
        SELECT (count(*) - 1)::int AS count FROM blocked
      `;
      if (waiters?.count === count) return;
      await delay(10);
    }
    throw new Error("Claims did not all wait for the fixture transaction");
  }

  async function withBlockedClaims(
    token: string,
    requests: (() => Promise<Response>)[],
    onBlocked?: () => Promise<unknown>
  ) {
    const hash = createHash("sha256").update(token).digest("hex");
    let results!: Promise<Response[]>;
    await prisma.$transaction(async (tx) => {
      await tx.$queryRaw`SELECT id FROM family_invites WHERE token_hash = ${hash} FOR UPDATE`;
      results = Promise.all(requests.map((request) => request()));
      await waitForBlockedClaims(tx, requests.length);
      await onBlocked?.();
    });
    return results;
  }

  it("joins with a Family Invite Token and returns the same Family on retry", async () => {
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.otherFamilyId,
          user_id: fixture.outsiderId,
        },
      },
      data: { status: "INACTIVE" },
    });
    const owner = await signFor(fixture.ownerId);
    const guest = await signFor(fixture.outsiderId);
    const { token } = await (
      await createInvite(fixture.familyId, owner)
    ).json();
    const expected = {
      id: fixture.familyId,
      name: "Test family",
      role: "MEMBER",
    };

    const first = await claimInvite(guest, token);
    expect(first.status).toBe(201);
    expect(await first.json()).toEqual(expected);

    const typedToken = token.toLowerCase().replace(/.{4}(?=.)/g, "$&-");
    // The claim now locks the Family row FOR UPDATE before the invite row
    // (#30 lock order), so the rename must commit from the transaction that
    // holds the invite lock instead of racing it from a second connection.
    const retryHash = createHash("sha256").update(token).digest("hex");
    let retry!: Promise<Response>;
    await prisma.$transaction(async (tx) => {
      await tx.$queryRaw`SELECT id FROM family_invites WHERE token_hash = ${retryHash} FOR UPDATE`;
      await tx.family.update({
        where: { id: fixture.familyId },
        data: { name: "Renamed Family" },
      });
      retry = claimInvite(guest, ` ${typedToken} `);
      await waitForBlockedClaims(tx, 1);
    });
    const retryResponse = await retry;
    expect(retryResponse.status).toBe(200);
    expect(await retryResponse.json()).toEqual({
      ...expected,
      name: "Renamed Family",
    });

    const otherMember = await signFor(fixture.memberId);
    const used = await claimInvite(otherMember, token);
    expect(used.status).toBe(409);
    expect(await used.json()).toMatchObject({ code: "INVITE_ALREADY_USED" });
  });

  it("returns 404 to a Profile outside the Family with an unknown Family Invite Token", async () => {
    const outsider = await signFor(fixture.outsiderId);
    const response = await claimInvite(outsider, "0000000000000000");
    expect(response.status).toBe(404);
    expect(await response.json()).toEqual(notFound);
    expect((await getFamily(fixture.familyId, outsider)).status).toBe(404);
  });

  it("lets only one Profile join when they claim the same Family Invite concurrently", async () => {
    await prisma.familyMember.updateMany({
      where: {
        user_id: { in: [fixture.ownerId, fixture.memberId] },
        status: "ACTIVE",
      },
      data: { status: "INACTIVE" },
    });
    const owner = await signFor(fixture.outsiderId);
    const { token } = await (
      await createInvite(fixture.otherFamilyId, owner)
    ).json();
    const claimants = await Promise.all([
      signFor(fixture.ownerId),
      signFor(fixture.memberId),
    ]);
    const results = await withBlockedClaims(
      token,
      claimants.map((auth) => () => claimInvite(auth, token))
    );
    const statuses = results.map(({ status }) => status).sort();
    expect(statuses).toEqual([201, 409]);
    const roster = await getFamilies(
      `/${fixture.otherFamilyId}/members`,
      owner
    );
    expect(await roster.json()).toHaveLength(2);
  });

  it("refuses an invite from another Family and leaves it unused", async () => {
    const currentMember = await signFor(fixture.memberId);
    const otherOwner = await signFor(fixture.outsiderId);
    const { token } = await (
      await createInvite(fixture.otherFamilyId, otherOwner)
    ).json();

    const response = await claimInvite(currentMember, token);
    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({
      code: "ALREADY_IN_FAMILY",
      message: "Already belongs to a Family",
    });
    expect(
      await prisma.familyInvite.findFirst({
        where: { family_id: fixture.otherFamilyId },
        select: { used_at: true, claimed_by: true },
      })
    ).toEqual({ used_at: null, claimed_by: null });
    expect(
      await prisma.familyMember.count({
        where: { user_id: fixture.memberId, status: "ACTIVE" },
      })
    ).toBe(1);
  });

  it("reactivates an inactive membership as a Member when rejoining", async () => {
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
        },
      },
      data: {
        status: "INACTIVE",
        status_text: "Away",
        status_emoji: "🏖️",
        status_expires_at: new Date(Date.now() + 60_000),
      },
    });
    const owner = await signFor(fixture.ownerId);
    const member = await signFor(fixture.memberId);
    const { token } = await (
      await createInvite(fixture.familyId, owner)
    ).json();

    const response = await claimInvite(member, token);
    expect(response.status).toBe(201);
    expect(await response.json()).toMatchObject({
      id: fixture.familyId,
      role: "MEMBER",
    });
    expect(
      await prisma.familyMember.findUnique({
        where: {
          family_id_user_id: {
            family_id: fixture.familyId,
            user_id: fixture.memberId,
          },
        },
        select: {
          role: true,
          status: true,
          status_text: true,
          status_emoji: true,
          status_expires_at: true,
        },
      })
    ).toEqual({
      role: "MEMBER",
      status: "ACTIVE",
      status_text: null,
      status_emoji: null,
      status_expires_at: null,
    });
  });

  it("allows only one of two Family claims to win for the same Profile", async () => {
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
        },
      },
      data: { status: "INACTIVE" },
    });
    const familyAOwner = await signFor(fixture.ownerId);
    const familyBOwner = await signFor(fixture.outsiderId);
    const member = await signFor(fixture.memberId);
    const [{ token: tokenA }, { token: tokenB }] = await Promise.all([
      (async () =>
        (await createInvite(fixture.familyId, familyAOwner)).json())(),
      (async () =>
        (await createInvite(fixture.otherFamilyId, familyBOwner)).json())(),
    ]);

    const results = await Promise.all([
      claimInvite(member, tokenA),
      claimInvite(member, tokenB),
    ]);
    expect(results.map(({ status }) => status).sort()).toEqual([201, 409]);
    const conflict = results.find(({ status }) => status === 409);
    expect(await conflict?.json()).toEqual({
      code: "ALREADY_IN_FAMILY",
      message: "Already belongs to a Family",
    });
    expect(
      await prisma.familyMember.count({
        where: { user_id: fixture.memberId, status: "ACTIVE" },
      })
    ).toBe(1);
    expect(
      await prisma.familyInvite.count({
        where: {
          claimed_by: fixture.memberId,
          used_at: { not: null },
        },
      })
    ).toBe(1);
  });

  it("returns 410 when an unused Family Invite expires while a concurrent membership wins", async () => {
    const owner = await signFor(fixture.ownerId);
    const guest = await signFor(fixture.outsiderId);
    const { token, expiresAt } = await (
      await createInvite(fixture.familyId, owner)
    ).json();
    const clock = app.select(FamilyModule).get(Clock, { strict: true });
    const expiry = new Date(expiresAt);
    const now = jest
      .spyOn(clock, "now")
      .mockReturnValue(new Date(expiry.getTime() - 1));
    let claim!: Promise<Response>;
    try {
      await prisma.familyMember.update({
        where: {
          family_id_user_id: {
            family_id: fixture.otherFamilyId,
            user_id: fixture.outsiderId,
          },
        },
        data: { status: "INACTIVE" },
      });
      await prisma.$transaction(async (tx) => {
        await tx.familyMember.create({
          data: {
            family_id: fixture.familyId,
            user_id: fixture.outsiderId,
            role: "MEMBER",
          },
        });
        claim = claimInvite(guest, token);
        await waitForBlockedClaims(tx, 1);
        now.mockReturnValue(expiry);
      });
      const response = await claim;
      expect(response.status).toBe(410);
      expect(await response.json()).toMatchObject({
        code: "INVITE_UNAVAILABLE",
      });
    } finally {
      now.mockRestore();
    }
  });

  it("publishes the authenticated Family Invite claim contract in Swagger", () => {
    const route = createApiDocument(app).paths["/v1/invites/claim"]?.post;
    expect(route?.security).toEqual([{ bearer: [] }]);
    expect(Object.keys(route?.responses ?? {})).toEqual([
      "200",
      "201",
      "400",
      "401",
      "404",
      "409",
      "410",
      "426",
      "429",
    ]);
    expect(route?.responses[429]).toMatchObject({
      description: expect.stringContaining(
        "RATE_LIMIT_INVITE_CLAIM_PROFILE=10/900"
      ),
      headers: { "Retry-After": { schema: { type: "integer" } } },
      content: {
        "application/json": {
          schema: { $ref: "#/components/schemas/ErrorResponseDto" },
        },
      },
    });
    for (const status of ["200", "201"]) {
      expect(route?.responses[status]).toHaveProperty(
        "content.application/json.schema.$ref",
        "#/components/schemas/MyFamilyDto"
      );
    }
  });

  it("lets an active Owner create a short-lived Family Invite", async () => {
    const token = await signFor(fixture.ownerId);
    const startedAt = Date.now();
    const response = await createInvite(fixture.familyId, token);
    expect(response.status).toBe(201);
    const invite = await response.json();
    expect(invite).toEqual({
      token: expect.stringMatching(/^[0-9A-HJKMNP-TV-Z]{16}$/),
      expiresAt: expect.stringMatching(/Z$/),
    });
    expect(Date.parse(invite.expiresAt)).toBeGreaterThanOrEqual(
      startedAt + 900_000
    );
    expect(Date.parse(invite.expiresAt)).toBeLessThanOrEqual(
      Date.now() + 900_000
    );
  });

  it("creates independent invites and persists only their hashes", async () => {
    const auth = await signFor(fixture.ownerId);
    const startedAt = Date.now();
    const ttls = [60, 3600];
    const responses = await Promise.all(
      ttls.map((ttl) => createInvite(fixture.familyId, auth, { ttl }))
    );
    expect(responses.map(({ status }) => status)).toEqual([201, 201]);
    const invites = await Promise.all(
      responses.map((response) => response.json())
    );
    const finishedAt = Date.now();
    expect(invites[0].token).not.toBe(invites[1].token);

    const saved = await prisma.familyInvite.findMany({
      where: { family_id: fixture.familyId },
    });
    expect(saved).toHaveLength(2);
    invites.forEach(({ token, expiresAt }, index) => {
      const ttlMs = ttls[index]! * 1_000;
      expect(Date.parse(expiresAt)).toBeGreaterThanOrEqual(startedAt + ttlMs);
      expect(Date.parse(expiresAt)).toBeLessThanOrEqual(finishedAt + ttlMs);
      expect(saved).toContainEqual(
        expect.objectContaining({
          token_hash: createHash("sha256").update(token).digest("hex"),
          created_by: fixture.ownerId,
          expires_at: new Date(expiresAt),
          used_at: null,
          revoked_at: null,
        })
      );
    });
  });

  it("refuses Family Invite creation by an outsider or a Member", async () => {
    const [outsider, member] = await Promise.all(
      [fixture.outsiderId, fixture.memberId].map(signFor)
    );
    const forbidden = await createInvite(fixture.familyId, member);
    expect(forbidden.status).toBe(403);
    expect(await forbidden.json()).toEqual({
      code: "FORBIDDEN",
      message: "Family Owner required",
    });

    for (const response of await Promise.all([
      createInvite(fixture.familyId, outsider),
      createInvite(crypto.randomUUID(), outsider),
    ])) {
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(notFound);
    }
    expect(
      await prisma.familyInvite.count({
        where: { family_id: fixture.familyId },
      })
    ).toBe(0);
  });

  it("lists only outstanding invites for the Owner, newest first, without any token material", async () => {
    const owner = await signFor(fixture.ownerId);
    const oldest = await seedInvite({
      createdAt: new Date("2026-01-01T00:00:00.000Z"),
      expiresAt: new Date("2099-01-01T00:00:00.000Z"),
    });
    const used = await seedInvite({
      createdAt: new Date("2026-01-04T00:00:00.000Z"),
      usedAt: new Date("2026-01-04T00:01:00.000Z"),
      claimedBy: fixture.memberId,
    });
    const newest = await seedInvite({
      createdAt: new Date("2026-01-03T00:00:00.000Z"),
      expiresAt: new Date("2099-06-01T00:00:00.000Z"),
    });
    await seedInvite({
      createdAt: new Date("2026-01-05T00:00:00.000Z"),
      expiresAt: new Date("2026-01-05T00:00:00.000Z"),
    });
    await seedInvite({
      createdAt: new Date("2026-01-06T00:00:00.000Z"),
      revokedAt: new Date("2026-01-06T00:01:00.000Z"),
    });
    await seedInvite({
      familyId: fixture.otherFamilyId,
      createdAt: new Date("2026-01-07T00:00:00.000Z"),
    });
    expect(used.used_at).not.toBeNull();

    const response = await listInvites(fixture.familyId, owner);
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual([
      {
        id: newest.id,
        createdAt: "2026-01-03T00:00:00.000Z",
        expiresAt: "2099-06-01T00:00:00.000Z",
        revokedAt: null,
      },
      {
        id: oldest.id,
        createdAt: "2026-01-01T00:00:00.000Z",
        expiresAt: "2099-01-01T00:00:00.000Z",
        revokedAt: null,
      },
    ]);
  });

  it("revokes an outstanding invite once, then claim returns 410", async () => {
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.otherFamilyId,
          user_id: fixture.outsiderId,
        },
      },
      data: { status: "INACTIVE" },
    });
    const owner = await signFor(fixture.ownerId);
    const guest = await signFor(fixture.outsiderId);
    const { token } = await (
      await createInvite(fixture.familyId, owner)
    ).json();
    const [listed] = (await (
      await listInvites(fixture.familyId, owner)
    ).json()) as {
      id: string;
      expiresAt: string;
    }[];

    const before = Date.now();
    const response = await revokeInvite(fixture.familyId, listed!.id, owner);
    const after = Date.now();
    expect(response.status).toBe(200);
    const summary = await response.json();
    expect(Object.keys(summary).sort()).toEqual([
      "createdAt",
      "expiresAt",
      "id",
      "revokedAt",
    ]);
    expect(summary.id).toBe(listed!.id);
    expect(summary.expiresAt).toBe(listed!.expiresAt);
    expect(summary.revokedAt).not.toBeNull();
    expect(Date.parse(summary.revokedAt)).toBeGreaterThanOrEqual(before);
    expect(Date.parse(summary.revokedAt)).toBeLessThanOrEqual(after);

    const claim = await claimInvite(guest, token);
    expect(claim.status).toBe(410);
    expect(await claim.json()).toMatchObject({ code: "INVITE_UNAVAILABLE" });
    expect(await (await listInvites(fixture.familyId, owner)).json()).toEqual(
      []
    );
  });

  it("keeps the first revokedAt on a repeated revoke", async () => {
    const owner = await signFor(fixture.ownerId);
    const invite = await seedInvite();
    const first = await revokeInvite(fixture.familyId, invite.id, owner);
    expect(first.status).toBe(200);
    const firstBody = await first.json();
    const second = await revokeInvite(fixture.familyId, invite.id, owner);
    expect(second.status).toBe(200);
    expect(await second.json()).toEqual(firstBody);
  });

  it("revokes an expired but unused invite", async () => {
    const owner = await signFor(fixture.ownerId);
    const invite = await seedInvite({
      expiresAt: new Date("2026-01-01T00:00:00.000Z"),
    });
    const response = await revokeInvite(fixture.familyId, invite.id, owner);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.id).toBe(invite.id);
    expect(body.revokedAt).not.toBeNull();
  });

  it("refuses to revoke a used invite with 409 and writes nothing", async () => {
    const owner = await signFor(fixture.ownerId);
    const invite = await seedInvite({
      usedAt: new Date("2026-01-02T00:00:00.000Z"),
      claimedBy: fixture.memberId,
    });
    const response = await revokeInvite(fixture.familyId, invite.id, owner);
    expect(response.status).toBe(409);
    expect(await response.json()).toMatchObject({
      code: "INVITE_ALREADY_USED",
    });
    expect(
      await prisma.familyInvite.findUnique({
        where: { id: invite.id },
        select: { revoked_at: true },
      })
    ).toEqual({ revoked_at: null });
  });

  it("refuses list and revoke to Members (403) and outsiders or missing resources (404)", async () => {
    const owner = await signFor(fixture.ownerId);
    const member = await signFor(fixture.memberId);
    const outsider = await signFor(fixture.outsiderId);
    const invite = await seedInvite();
    const otherFamilyInvite = await seedInvite({
      familyId: fixture.otherFamilyId,
    });

    for (const response of [
      await listInvites(fixture.familyId, member),
      await revokeInvite(fixture.familyId, invite.id, member),
    ]) {
      expect(response.status).toBe(403);
      expect(await response.json()).toEqual({
        code: "FORBIDDEN",
        message: "Family Owner required",
      });
    }

    for (const response of [
      await listInvites(fixture.familyId, outsider),
      await revokeInvite(fixture.familyId, invite.id, outsider),
      await listInvites(crypto.randomUUID(), owner),
      await revokeInvite(crypto.randomUUID(), invite.id, owner),
      await revokeInvite(fixture.familyId, otherFamilyInvite.id, owner),
      await revokeInvite(fixture.familyId, crypto.randomUUID(), owner),
    ]) {
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(notFound);
    }
    expect(
      await prisma.familyInvite.findUnique({
        where: { id: invite.id },
        select: { revoked_at: true },
      })
    ).toEqual({ revoked_at: null });
  });

  it("publishes the list and revoke invite contracts in Swagger", () => {
    const document = createApiDocument(app);
    const list = document.paths["/v1/families/{id}/invites"]?.get;
    expect(list?.security).toEqual([{ bearer: [] }]);
    expect(Object.keys(list?.responses ?? {})).toEqual([
      "200",
      "400",
      "401",
      "403",
      "404",
      "426",
    ]);
    expect(list?.responses["200"]).toHaveProperty(
      "content.application/json.schema.items.$ref",
      "#/components/schemas/FamilyInviteSummaryDto"
    );
    const revoke =
      document.paths["/v1/families/{id}/invites/{inviteId}/revoke"]?.post;
    expect(revoke?.security).toEqual([{ bearer: [] }]);
    expect(Object.keys(revoke?.responses ?? {})).toEqual([
      "200",
      "400",
      "401",
      "403",
      "404",
      "409",
      "426",
    ]);
    expect(revoke?.responses["200"]).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/FamilyInviteSummaryDto"
    );
    expect(revoke?.requestBody).toBeUndefined();
    expect(document.components?.schemas?.FamilyInviteSummaryDto).toMatchObject({
      required: ["id", "createdAt", "expiresAt", "revokedAt"],
      properties: {
        id: { type: "string", format: "uuid" },
        createdAt: { type: "string", format: "date-time" },
        expiresAt: { type: "string", format: "date-time" },
        revokedAt: { type: "string", format: "date-time", nullable: true },
      },
    });
  });

  it("refuses a Family Invite when the Owner's concurrent deactivation commits first", async () => {
    const owner = await signFor(fixture.ownerId);
    let request!: Promise<Response>;
    await prisma.$transaction(async (tx) => {
      await tx.familyMember.update({
        where: {
          family_id_user_id: {
            family_id: fixture.familyId,
            user_id: fixture.ownerId,
          },
        },
        data: { status: "INACTIVE" },
      });
      let finished = false;
      request = createInvite(fixture.familyId, owner);
      const markFinished = () => {
        finished = true;
      };
      void request.then(markFinished, markFinished);
      // Keep the update uncommitted until the request waits for it or finishes.
      while (!finished) {
        const [result] = await tx.$queryRaw<{ blocked: boolean }[]>`
          SELECT EXISTS (
            SELECT 1 FROM pg_locks
            WHERE NOT granted AND pg_backend_pid() = ANY(pg_blocking_pids(pid))
          ) AS blocked
        `;
        if (result?.blocked) break;
        await delay(10);
      }
    });
    const response = await request;
    expect(response.status).toBe(404);
    expect(await response.json()).toEqual(notFound);
  });

  it("validates Family Invite input and requires an Auth Session", async () => {
    const token = await signFor(fixture.ownerId);
    const invalid = [
      null,
      [],
      900,
      { ttl: null },
      { ttl: "900" },
      { ttl: 59 },
      { ttl: 60.5 },
      { ttl: 3601 },
    ];
    for (const body of invalid) {
      const response = await createInvite(fixture.familyId, token, body);
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        code: "VALIDATION_FAILED",
        message: "Validation failed",
      });
    }
    expect((await createInvite("bad-id", token)).status).toBe(400);
    expect((await createInvite(fixture.familyId)).status).toBe(401);
  });

  it("limits Family Invite creation to 20 attempts per Profile per window", async () => {
    const token = await signFor(fixture.ownerId);
    for (let attempt = 0; attempt < 20; attempt++) {
      expect((await createInvite(fixture.familyId, token)).status).toBe(201);
    }
    const blocked = await createInvite(fixture.familyId, token);
    expect(blocked.status).toBe(429);
    expect(await blocked.json()).toEqual({
      code: "TOO_MANY_REQUESTS",
      message: "Too many requests",
    });
    const retryAfter = Number(blocked.headers.get("retry-after"));
    expect(retryAfter).toBeGreaterThan(0);
    expect(retryAfter).toBeLessThanOrEqual(900);
    expect(
      await prisma.familyInvite.count({
        where: { family_id: fixture.familyId },
      })
    ).toBe(20);
    // Unauthenticated requests still fail JWT before any counting.
    expect((await createInvite(fixture.familyId)).status).toBe(401);
  });

  it("counts invalid Family Invite attempts toward the Profile limit", async () => {
    const token = await signFor(fixture.ownerId);
    for (let attempt = 0; attempt < 20; attempt++) {
      expect(
        (await createInvite(fixture.familyId, token, { ttl: 59 })).status
      ).toBe(400);
    }
    expect((await createInvite(fixture.familyId, token)).status).toBe(429);
    expect(
      await prisma.familyInvite.count({
        where: { family_id: fixture.familyId },
      })
    ).toBe(0);
  });

  it("publishes the Family Invite contract in Swagger", () => {
    const document = createApiDocument(app);
    const operation = document.paths["/v1/families/{id}/invites"]?.post;
    expect(operation?.security).toEqual([{ bearer: [] }]);
    expect(Object.keys(operation?.responses ?? {})).toEqual([
      "201",
      "400",
      "401",
      "403",
      "404",
      "426",
      "429",
    ]);
    expect(operation?.responses[429]).toMatchObject({
      description: expect.stringContaining(
        "RATE_LIMIT_INVITE_CREATE_PROFILE=20/900"
      ),
      headers: { "Retry-After": { schema: { type: "integer" } } },
      content: {
        "application/json": {
          schema: { $ref: "#/components/schemas/ErrorResponseDto" },
        },
      },
    });
    expect(operation?.requestBody).toMatchObject({
      required: false,
      content: {
        "application/json": {
          schema: { $ref: "#/components/schemas/CreateFamilyInviteDto" },
        },
      },
    });
    expect(document.components?.schemas?.CreateFamilyInviteDto).toMatchObject({
      properties: {
        ttl: { type: "integer", default: 900, minimum: 60, maximum: 3600 },
      },
    });
    expect(operation?.responses["201"]).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/FamilyInviteDto"
    );
  });

  it("maps HTTP parser failures to the Family Invite validation envelope", async () => {
    const auth = await signFor(fixture.ownerId);
    for (const [contentType, body] of [
      ["application/octet-stream", "not JSON"],
      ["application/json", JSON.stringify({ ttl: "x".repeat(1_048_576) })],
    ] as const) {
      const response = await fetch(
        `${url}/v1/families/${fixture.familyId}/invites`,
        {
          method: "POST",
          headers: {
            ...clientHeaders,
            Authorization: `Bearer ${auth}`,
            "Content-Type": contentType,
          },
          body,
        }
      );
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        code: "VALIDATION_FAILED",
        message: "Validation failed",
      });
    }
  });

  it("refuses concurrent new Family requests when the Profile is already a member", async () => {
    const token = await signFor(fixture.ownerId);
    const responses = await Promise.all([
      createFamily(token, crypto.randomUUID(), "Retry Family A"),
      createFamily(token, crypto.randomUUID(), "Retry Family B"),
    ]);
    expect(responses.map(({ status }) => status).sort()).toEqual([409, 409]);
    for (const response of responses) {
      expect(await response.json()).toEqual({
        code: "ALREADY_IN_FAMILY",
        message: "Already belongs to a Family",
      });
    }
    expect(
      await prisma.family.count({
        where: { name: { in: ["Retry Family A", "Retry Family B"] } },
      })
    ).toBe(0);
    expect(
      await prisma.familyMember.count({
        where: { user_id: fixture.ownerId, role: "OWNER", status: "ACTIVE" },
      })
    ).toBe(1);
    expect(
      await prisma.familyCreateRequest.count({
        where: { profile_id: fixture.ownerId },
      })
    ).toBe(0);
  });

  it("creates one Family and one active Owner for a concurrent retry", async () => {
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.ownerId,
        },
      },
      data: { status: "INACTIVE" },
    });
    const token = await signFor(fixture.ownerId);
    const requestId = crypto.randomUUID();
    const responses = await Promise.all([
      createFamily(token, requestId, "  Retry Family  "),
      createFamily(token, requestId, "Retry Family"),
    ]);
    expect(responses.map(({ status }) => status).sort()).toEqual([200, 201]);
    const [first, second] = await Promise.all(
      responses.map((response) => response.json())
    );
    expect(first).toEqual({ id: expect.any(String), name: "Retry Family" });
    expect(second).toEqual(first);
    expect(await prisma.family.count({ where: { name: "Retry Family" } })).toBe(
      1
    );
    expect(
      await prisma.familyMember.count({
        where: { user_id: fixture.ownerId, role: "OWNER", status: "ACTIVE" },
      })
    ).toBe(1);
  });

  it("scopes retry keys to the original Profile and rejects a changed name", async () => {
    await prisma.familyMember.updateMany({
      where: {
        user_id: { in: [fixture.ownerId, fixture.memberId] },
        status: "ACTIVE",
      },
      data: { status: "INACTIVE" },
    });
    const owner = await signFor(fixture.ownerId);
    const sameProfile = await signFor(fixture.ownerId);
    const otherProfile = await signFor(fixture.memberId);
    const key = crypto.randomUUID();
    const [first, second] = await Promise.all([
      createFamily(owner, key, "Common name"),
      createFamily(otherProfile, key, "Common name"),
    ]);
    expect([first.status, second.status]).toEqual([201, 201]);
    const original = await first.json();
    expect((await second.json()).id).not.toBe(original.id);
    const replay = await createFamily(sameProfile, key, " Common name ");
    expect(replay.status).toBe(200);
    expect(await replay.json()).toEqual(original);
    const conflict = await createFamily(owner, key, "Changed name");
    expect(conflict.status).toBe(409);
    expect(await conflict.json()).toMatchObject({
      code: "REQUEST_ID_CONFLICT",
    });
    expect(
      (await createFamily(owner, crypto.randomUUID(), "Common name")).status
    ).toBe(409);
  });

  it("replays after transfer and refuses after access loss or dissolution", async () => {
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.ownerId,
        },
      },
      data: { status: "INACTIVE" },
    });
    const token = await signFor(fixture.ownerId);
    const key = crypto.randomUUID();
    const created = await createFamily(token, key, "Transferred Family");
    expect(created.status).toBe(201);
    const family = await created.json();
    const formerOwner = { family_id: family.id, user_id: fixture.ownerId };
    await prisma.$transaction([
      prisma.familyMember.update({
        where: {
          family_id_user_id: {
            family_id: fixture.familyId,
            user_id: fixture.memberId,
          },
        },
        data: { status: "INACTIVE" },
      }),
      prisma.familyMember.update({
        where: { family_id_user_id: formerOwner },
        data: { role: "MEMBER" },
      }),
      prisma.familyMember.create({
        data: {
          family_id: family.id,
          user_id: fixture.memberId,
          role: "OWNER",
        },
      }),
    ]);
    expect((await createFamily(token, key, "Transferred Family")).status).toBe(
      200
    );
    await prisma.familyMember.update({
      where: { family_id_user_id: formerOwner },
      data: { status: "INACTIVE" },
    });
    const revoked = await createFamily(token, key, "Different name");
    expect(revoked.status).toBe(404);
    expect(await revoked.json()).toEqual(notFound);
    expect(
      await prisma.family.count({
        where: { name: { in: ["Transferred Family", "Different name"] } },
      })
    ).toBe(1);
    expect(
      await prisma.familyMember.findUnique({
        where: { family_id_user_id: formerOwner },
        select: { role: true, status: true },
      })
    ).toEqual({ role: "MEMBER", status: "INACTIVE" });
    await prisma.family.delete({ where: { id: family.id } });
    const dissolved = await createFamily(token, key, "Transferred Family");
    expect(dissolved.status).toBe(404);
    expect(await dissolved.json()).toEqual(notFound);
    expect(
      await prisma.family.count({ where: { name: "Transferred Family" } })
    ).toBe(0);
    expect(
      await prisma.familyMember.count({ where: { user_id: fixture.ownerId } })
    ).toBe(1);
  });

  it("lists the caller's only active Family membership", async () => {
    const token = await signFor(fixture.memberId);
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
        },
      },
      data: { joined_at: new Date("2020-01-01T00:00:00Z") },
    });
    const response = await getFamilies("", token);
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual([
      { id: fixture.familyId, name: "Test family", role: "MEMBER" },
    ]);
    const created = await createFamily(token, crypto.randomUUID(), "My Family");
    expect(created.status).toBe(409);
    expect(await created.json()).toEqual({
      code: "ALREADY_IN_FAMILY",
      message: "Already belongs to a Family",
    });
    expect(await (await getFamilies("", token)).json()).toEqual([
      { id: fixture.familyId, name: "Test family", role: "MEMBER" },
    ]);
    await prisma.familyMember.updateMany({
      where: { user_id: fixture.memberId },
      data: { status: "INACTIVE" },
    });
    expect(await (await getFamilies("", token)).json()).toEqual([]);
  });

  it("lists only active members and refuses outsiders or revoked memberships", async () => {
    const path = `/${fixture.familyId}/members`;
    const outsider = await signFor(fixture.outsiderId);
    const member = await signFor(fixture.memberId);
    const owner = await signFor(fixture.ownerId);
    for (const response of [
      await getFamilies(path, outsider),
      await getFamilies(`/${crypto.randomUUID()}/members`, member),
    ]) {
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(notFound);
    }
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.otherFamilyId,
          user_id: fixture.outsiderId,
        },
      },
      data: { status: "INACTIVE" },
    });
    await prisma.$transaction([
      prisma.familyMember.update({
        where: {
          family_id_user_id: {
            family_id: fixture.familyId,
            user_id: fixture.ownerId,
          },
        },
        data: { joined_at: new Date("2026-01-03T00:00:00Z") },
      }),
      prisma.familyMember.update({
        where: {
          family_id_user_id: {
            family_id: fixture.familyId,
            user_id: fixture.memberId,
          },
        },
        data: { joined_at: new Date("2026-01-02T00:00:00Z") },
      }),
      prisma.familyMember.create({
        data: {
          family_id: fixture.familyId,
          user_id: fixture.outsiderId,
          role: "MEMBER",
          joined_at: new Date("2026-01-01T00:00:00Z"),
        },
      }),
    ]);
    const expectedRoster = [
      {
        userId: fixture.ownerId,
        displayName: "E2E profile",
        avatarVersion: null,
        role: "OWNER",
        statusText: null,
        statusEmoji: null,
        statusExpiresAt: null,
      },
      {
        userId: fixture.outsiderId,
        displayName: "E2E profile",
        avatarVersion: null,
        role: "MEMBER",
        statusText: null,
        statusEmoji: null,
        statusExpiresAt: null,
      },
      {
        userId: fixture.memberId,
        displayName: "E2E profile",
        avatarVersion: null,
        role: "MEMBER",
        statusText: null,
        statusEmoji: null,
        statusExpiresAt: null,
      },
    ];
    for (const token of [member, owner]) {
      const response = await getFamilies(path, token);
      expect(response.status).toBe(200);
      expect(await response.json()).toEqual(expectedRoster);
    }
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
        },
      },
      data: { status: "INACTIVE" },
    });
    const revoked = await getFamilies(path, member);
    expect(revoked.status).toBe(404);
    expect(await revoked.json()).toEqual(notFound);
    expect(await (await getFamilies(path, owner)).json()).toEqual(
      expectedRoster.slice(0, 2)
    );
  });

  it("lets a member set, overwrite and clear only their own quick status", async () => {
    const member = await signFor(fixture.memberId);
    const owner = await signFor(fixture.ownerId);
    const before = Date.now();
    const set = await memberStatus(member, "PUT", {
      text: " At school ",
      emoji: "🎓",
      ttlSeconds: 3600,
    });
    expect(set.status).toBe(200);
    const setBody = (await set.json()) as {
      statusText: string;
      statusEmoji: string | null;
      statusExpiresAt: string;
    };
    expect(setBody.statusText).toBe("At school");
    expect(setBody.statusEmoji).toBe("🎓");
    const expiresAt = new Date(setBody.statusExpiresAt).getTime();
    expect(expiresAt).toBeGreaterThanOrEqual(before + 3_600_000);
    expect(expiresAt).toBeLessThanOrEqual(Date.now() + 3_600_000);

    const listed = (await (
      await getFamilies(`/${fixture.familyId}/members`, owner)
    ).json()) as {
      userId: string;
      statusText: string | null;
      statusEmoji: string | null;
      statusExpiresAt: string | null;
    }[];
    expect(listed.find((m) => m.userId === fixture.memberId)).toMatchObject({
      statusText: "At school",
      statusEmoji: "🎓",
      statusExpiresAt: setBody.statusExpiresAt,
    });
    expect(listed.find((m) => m.userId === fixture.ownerId)).toMatchObject({
      statusText: null,
      statusEmoji: null,
      statusExpiresAt: null,
    });

    // PUT replaces the whole status: omitting emoji clears the previous one.
    const overwritten = await memberStatus(member, "PUT", {
      text: "In a meeting",
      ttlSeconds: 7200,
    });
    expect(overwritten.status).toBe(200);
    expect(await overwritten.json()).toMatchObject({
      statusText: "In a meeting",
      statusEmoji: null,
    });

    expect((await memberStatus(member, "DELETE")).status).toBe(204);
    expect((await memberStatus(member, "DELETE")).status).toBe(204);
    const cleared = (await (
      await getFamilies(`/${fixture.familyId}/members`, owner)
    ).json()) as {
      userId: string;
      statusText: string | null;
    }[];
    expect(
      cleared.find((m) => m.userId === fixture.memberId)?.statusText
    ).toBeNull();
  });

  it("rejects invalid quick status input", async () => {
    const member = await signFor(fixture.memberId);
    for (const body of [
      { text: "x".repeat(41), ttlSeconds: 3600 },
      { text: "   ", ttlSeconds: 3600 },
      { text: "ok", emoji: "a".repeat(33), ttlSeconds: 3600 },
      { text: "ok", ttlSeconds: 59 },
      { text: "ok", ttlSeconds: 86_401 },
      { ttlSeconds: 3600 },
    ]) {
      expect((await memberStatus(member, "PUT", body)).status).toBe(400);
    }
  });

  it("omits expired quick statuses from member and location responses", async () => {
    const member = await signFor(fixture.memberId);
    const owner = await signFor(fixture.ownerId);
    expect(
      (
        await memberStatus(member, "PUT", {
          text: "At school",
          ttlSeconds: 3600,
        })
      ).status
    ).toBe(200);
    await prisma.locationShare.create({
      data: {
        family_id: fixture.familyId,
        owner_user_id: fixture.memberId,
        command_id: crypto.randomUUID(),
        expires_at: new Date(Date.now() + 3_600_000),
      },
    });
    const before = (await (
      await getFamilies(`/${fixture.familyId}/locations`, owner)
    ).json()) as {
      members: { userId: string; statusText: string | null }[];
    };
    expect(
      before.members.find((m) => m.userId === fixture.memberId)?.statusText
    ).toBe("At school");

    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
        },
      },
      data: { status_expires_at: new Date(Date.now() - 1000) },
    });
    const members = (await (
      await getFamilies(`/${fixture.familyId}/members`, owner)
    ).json()) as {
      userId: string;
      statusText: string | null;
      statusEmoji: string | null;
      statusExpiresAt: string | null;
    }[];
    expect(members.find((m) => m.userId === fixture.memberId)).toMatchObject({
      statusText: null,
      statusEmoji: null,
      statusExpiresAt: null,
    });
    const after = (await (
      await getFamilies(`/${fixture.familyId}/locations`, owner)
    ).json()) as {
      members: { userId: string; statusText: string | null }[];
    };
    expect(
      after.members.find((m) => m.userId === fixture.memberId)?.statusText
    ).toBeNull();
  });

  it("refuses quick status changes from outsiders and inactive members", async () => {
    const outsider = await signFor(fixture.outsiderId);
    for (const method of ["PUT", "DELETE"]) {
      const response = await memberStatus(
        outsider,
        method,
        method === "PUT" ? { text: "At school", ttlSeconds: 3600 } : undefined
      );
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(notFound);
    }

    const member = await signFor(fixture.memberId);
    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
        },
      },
      data: { status: "INACTIVE" },
    });
    const inactive = await memberStatus(member, "PUT", {
      text: "At school",
      ttlSeconds: 3600,
    });
    expect(inactive.status).toBe(404);
    expect(await inactive.json()).toEqual(notFound);
  });

  it("validates creation input and applies the standard version and auth guards", async () => {
    const token = await signFor(fixture.ownerId);
    for (const [key, name] of [
      ["not-a-uuid", "Name"],
      [crypto.randomUUID(), "   "],
      [crypto.randomUUID(), "x".repeat(61)],
    ]) {
      const response = await createFamily(token, key!, name!);
      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "VALIDATION_FAILED",
      });
    }
    expect((await getFamilies("/bad-id/members", token)).status).toBe(400);
    expect((await getFamilies("", token, "1.0.0")).status).toBe(426);
    expect((await getFamilies("")).status).toBe(401);
  });

  it("publishes the three operation contracts in Swagger", () => {
    const document = createApiDocument(app);
    const families = document.paths["/v1/families"];
    const roster = document.paths["/v1/families/{id}/members"]?.get;
    for (const operation of [families?.post, families?.get, roster]) {
      expect(operation?.security).toEqual([{ bearer: [] }]);
      expect(operation?.responses).toHaveProperty("401");
      expect(operation?.responses).toHaveProperty("426");
    }
    expect(Object.keys(families?.post?.responses ?? {})).toEqual([
      "200",
      "201",
      "400",
      "401",
      "404",
      "409",
      "426",
    ]);
    expect(families?.post?.requestBody).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/CreateFamilyDto"
    );
    expect(document.components?.schemas?.CreateFamilyDto).toMatchObject({
      required: ["name", "requestId"],
    });
    expect(families?.get?.responses["200"]).toHaveProperty(
      "content.application/json.schema.items.$ref",
      "#/components/schemas/MyFamilyDto"
    );
    expect(roster?.responses["200"]).toHaveProperty(
      "content.application/json.schema.items.$ref",
      "#/components/schemas/FamilyMemberDto"
    );
  });

  it.each(["OWNER", "MEMBER"])(
    "returns the family summary to an active %s",
    async (role) => {
      const profileId = role === "OWNER" ? fixture.ownerId : fixture.memberId;
      const token = await signFor(profileId);
      const response = await getFamily(fixture.familyId, token);

      expect(response.status).toBe(200);
      expect(await response.json()).toEqual({
        id: fixture.familyId,
        name: "Test family",
      });
    }
  );

  it("uses the current membership status with the same JWT", async () => {
    const token = await signFor(fixture.memberId);
    const activeResponse = await getFamily(fixture.familyId, token);
    expect(activeResponse.status).toBe(200);

    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
        },
      },
      data: { status: "INACTIVE" },
    });

    const inactiveResponse = await getFamily(fixture.familyId, token);
    expect(inactiveResponse.status).toBe(404);
    expect(await inactiveResponse.json()).toEqual(notFound);
  });

  it("returns the same not-found response for an outsider and a missing family", async () => {
    const outsiderToken = await signFor(fixture.outsiderId);
    const memberToken = await signFor(fixture.memberId);
    const missingFamilyId = "019a1234-5678-7000-8000-000000000001";

    for (const response of [
      await getFamily(fixture.familyId, outsiderToken),
      await getFamily(missingFamilyId, memberToken),
    ]) {
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(notFound);
    }
  });

  it("requires a valid JWT and validates the family UUID", async () => {
    const invalidToken = await new JwtService({
      secret: crypto.randomUUID(),
    }).signAsync({ sub: fixture.memberId });
    const invalidSubject = await signer.signAsync({ sub: "not-a-profile-id" });
    const legacyToken = await signer.signAsync(
      { sub: fixture.memberId },
      { expiresIn: 60 }
    );
    for (const token of [
      undefined,
      invalidToken,
      invalidSubject,
      legacyToken,
    ]) {
      const response = await getFamily(fixture.familyId, token);
      expect(response.status).toBe(401);
      expect(await response.json()).toEqual({
        code: "UNAUTHORIZED",
        message: "Unauthorized",
      });
    }

    const memberToken = await signFor(fixture.memberId);
    const malformedId = await getFamily("not-a-uuid", memberToken);
    expect(malformedId.status).toBe(400);
    expect(await malformedId.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Validation failed",
    });
  });

  it("documents the endpoint error envelopes in Swagger", () => {
    const document = SwaggerModule.createDocument(
      app,
      new DocumentBuilder().addBearerAuth().build()
    );
    const responses = document.paths["/v1/families/{id}"]?.get?.responses;
    const responseExample = (status: "400" | "401" | "404") => {
      const response = responses?.[status];
      if (!response || "$ref" in response) return undefined;
      return response.content?.["application/json"]?.example;
    };

    expect(responseExample("400")).toEqual({
      code: "VALIDATION_FAILED",
      message: "Validation failed",
    });
    expect(responseExample("401")).toEqual({
      code: "UNAUTHORIZED",
      message: "Unauthorized",
    });
    expect(responseExample("404")).toEqual(notFound);
  });

  function createShare(token: string, expiry?: string) {
    return fetch(`${url}/v1/shares`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        familyId: fixture.familyId,
        expiry,
        commandId: crypto.randomUUID(),
      }),
    });
  }

  it("preserves the requested location share expiry and rejects outsiders", async () => {
    const [owner, outsider] = await Promise.all(
      [fixture.ownerId, fixture.outsiderId].map(signFor)
    );
    const expiry = new Date(Date.now() + 24 * 60 * 60 * 1_000).toISOString();
    const denied = await createShare(outsider, expiry);
    expect(denied.status).toBe(404);
    expect(await denied.json()).toEqual(notFound);

    const created = await createShare(owner, expiry);
    expect(created.status).toBe(201);
    expect(await created.json()).toMatchObject({
      expiresAt: expiry,
      ownerUserId: fixture.ownerId,
    });
    const shares = await prisma.locationShare.findMany({
      where: { family_id: fixture.familyId },
      select: { expires_at: true },
    });
    expect(shares).toEqual([{ expires_at: new Date(expiry) }]);
  });

  it("rejects a missing, invalid or elapsed location share expiry", async () => {
    const owner = await signFor(fixture.ownerId);
    for (const expiry of [
      undefined,
      "2099-02-30T00:00:00Z",
      new Date(0).toISOString(),
    ]) {
      const response = await createShare(owner, expiry);
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        code: "VALIDATION_FAILED",
        message: "Validation failed",
      });
    }
    expect(
      await prisma.locationShare.count({
        where: { family_id: fixture.familyId },
      })
    ).toBe(0);
  });
});
