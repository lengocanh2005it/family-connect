import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { configureApp } from "../src/configure-app.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

const SECRET = "w3-n1-privacy-test-secret-at-least-32-bytes";

describe("Privacy API (W3-N1) with PostgreSQL", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  const signer = new JwtService({ secret: SECRET });
  const previousSecret = process.env.JWT_SECRET;
  const previousMinimum = process.env.MIN_SUPPORTED_APP_VERSION;
  const clientHeaders = {
    "X-Client-Platform": "android",
    "X-Client-Version": "2.0.0",
  };
  let ids: {
    familyId: string;
    otherFamilyId: string;
    ownerId: string;
    memberId: string;
    leftId: string;
    outsiderId: string;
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
    ids = {
      familyId: crypto.randomUUID(),
      otherFamilyId: crypto.randomUUID(),
      ownerId: crypto.randomUUID(),
      memberId: crypto.randomUUID(),
      leftId: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
    };
    const names: Record<string, string> = {
      [ids.ownerId]: "Owner",
      [ids.memberId]: "Member",
      [ids.leftId]: "Left",
      [ids.outsiderId]: "Outsider",
    };
    await prisma.profile.createMany({
      data: Object.entries(names).map(([id, name]) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: name,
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
          family_id: ids.familyId,
          user_id: ids.leftId,
          role: "MEMBER",
          status: "INACTIVE",
        },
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
      where: { id: { in: Object.values(ids) } },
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

  function seedShare(
    ownerId: string,
    options: {
      familyId?: string;
      recipients?: string[];
      expiresInMs?: number;
      state?: "ACTIVE" | "STOPPED";
    } = {}
  ) {
    const recipients = options.recipients;
    return prisma.locationShare.create({
      data: {
        owner_user_id: ownerId,
        family_id: options.familyId ?? ids.familyId,
        command_id: crypto.randomUUID(),
        expires_at: new Date(Date.now() + (options.expiresInMs ?? 600_000)),
        state: options.state ?? "ACTIVE",
        visibility_mode: recipients ? "RECIPIENTS" : "FAMILY",
        recipients: recipients
          ? { create: recipients.map((id) => ({ recipient_user_id: id })) }
          : undefined,
      },
    });
  }

  async function getPrivacy(token?: string) {
    const headers = new Headers(clientHeaders);
    if (token) headers.set("Authorization", `Bearer ${token}`);
    return fetch(`${url}/v1/me/privacy`, { headers });
  }

  function requestDeletion(token: string | undefined, body: unknown) {
    const headers = new Headers({
      ...clientHeaders,
      "Content-Type": "application/json",
    });
    if (token) headers.set("Authorization", `Bearer ${token}`);
    return fetch(`${url}/v1/me/deletion-requests`, {
      method: "POST",
      headers,
      body: JSON.stringify(body),
    });
  }

  it("lists my FAMILY share with the active members who can see it", async () => {
    const share = await seedShare(ids.ownerId);
    const response = await getPrivacy(await signFor(ids.ownerId));
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({
      shares: [
        {
          shareId: share.id,
          familyId: ids.familyId,
          familyName: "Test family",
          visibilityMode: "FAMILY",
          startedAt: share.started_at.toISOString(),
          expiresAt: share.expires_at.toISOString(),
          // Not the caller, not the member who left, not the other family.
          viewers: [{ userId: ids.memberId, displayName: "Member" }],
        },
      ],
    });
  });

  it("lists only recipients who are still active members for a RECIPIENTS share", async () => {
    await seedShare(ids.ownerId, { recipients: [ids.memberId, ids.leftId] });
    const body = (await (
      await getPrivacy(await signFor(ids.ownerId))
    ).json()) as {
      shares: Array<{ viewers: Array<{ userId: string }> }>;
    };
    expect(body.shares[0]?.viewers.map((v) => v.userId)).toEqual([
      ids.memberId,
    ]);
  });

  it("never shows another user's shares, even inside the same family", async () => {
    await seedShare(ids.ownerId);
    const asMember = await getPrivacy(await signFor(ids.memberId));
    expect(await asMember.json()).toEqual({ shares: [] });
    const asOutsider = await getPrivacy(await signFor(ids.outsiderId));
    expect(await asOutsider.json()).toEqual({ shares: [] });
  });

  it("leaves out stopped and expired shares and shares in a family I left", async () => {
    await seedShare(ids.ownerId, { state: "STOPPED" });
    await seedShare(ids.ownerId, { expiresInMs: -1_000 });
    await seedShare(ids.leftId);
    expect(await (await getPrivacy(await signFor(ids.ownerId))).json()).toEqual(
      { shares: [] }
    );
    expect(await (await getPrivacy(await signFor(ids.leftId))).json()).toEqual({
      shares: [],
    });
  });

  it("requires a signed-in caller", async () => {
    expect((await getPrivacy()).status).toBe(401);
    expect((await requestDeletion(undefined, {})).status).toBe(401);
  });

  it("stores one pending deletion request and returns it again on a repeat", async () => {
    const token = await signFor(ids.ownerId);
    const first = await requestDeletion(token, {
      reason: "  remove everything  ",
    });
    expect(first.status).toBe(201);
    const created = (await first.json()) as {
      id: string;
      status: string;
      createdAt: string;
    };
    expect(created).toMatchObject({ status: "PENDING" });

    const again = await requestDeletion(token, {});
    expect(again.status).toBe(200);
    expect(await again.json()).toEqual(created);

    const rows = await prisma.dataDeletionRequest.findMany({
      where: { profile_id: ids.ownerId },
    });
    expect(rows).toHaveLength(1);
    expect(rows[0]).toMatchObject({
      id: created.id,
      reason: "remove everything",
      status: "PENDING",
    });
    // Only stored: the profile and its share data are untouched.
    expect(await prisma.profile.count({ where: { id: ids.ownerId } })).toBe(1);
  });

  it("lets only one of two concurrent requests in", async () => {
    const token = await signFor(ids.memberId);
    const responses = await Promise.all([
      requestDeletion(token, {}),
      requestDeletion(token, {}),
    ]);
    expect(responses.map((r) => r.status).sort()).toEqual([200, 201]);
    expect(
      await prisma.dataDeletionRequest.count({
        where: { profile_id: ids.memberId },
      })
    ).toBe(1);
  });

  it("rejects a reason over 500 characters", async () => {
    const response = await requestDeletion(await signFor(ids.ownerId), {
      reason: "x".repeat(501),
    });
    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({ code: "VALIDATION_FAILED" });
  });
});
