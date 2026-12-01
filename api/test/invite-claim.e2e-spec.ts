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

const SECRET = "w2-n1-test-secret";
const unavailable = {
  code: "INVITE_UNAVAILABLE",
  message: "Invite is invalid or has expired",
};

describe("Family Invite claim with PostgreSQL", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let familyId: string;
  let ownerId: string;
  let profileIds: string[];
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
    familyId = crypto.randomUUID();
    profileIds = [];
    ownerId = await newProfile();
    await prisma.family.create({
      data: {
        id: familyId,
        name: "Claim family",
        family_members: { create: { user_id: ownerId, role: "OWNER" } },
      },
    });
  });

  afterEach(async () => {
    await prisma.family.deleteMany({
      where: {
        OR: [
          { id: familyId },
          { family_members: { some: { user_id: { in: profileIds } } } },
        ],
      },
    });
    await prisma.profile.deleteMany({ where: { id: { in: profileIds } } });
  });

  async function newProfile() {
    const id = crypto.randomUUID();
    profileIds.push(id);
    await prisma.profile.create({
      data: {
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "Claim profile",
      },
    });
    return id;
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

  async function createInvite(): Promise<string> {
    return (await issueInvite()).token;
  }

  async function issueInvite(): Promise<{ id: string; token: string }> {
    const response = await fetch(`${url}/v1/families/${familyId}/invites`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await signFor(ownerId)}`,
      },
    });
    expect(response.status).toBe(201);
    return response.json();
  }

  function revoke(auth: string, inviteId: string, family = familyId) {
    return fetch(`${url}/v1/families/${family}/invites/${inviteId}`, {
      method: "DELETE",
      headers: { ...clientHeaders, Authorization: `Bearer ${auth}` },
    });
  }

  function claim(auth: string | undefined, body: unknown, version = "2.0.0") {
    const headers = new Headers({
      ...clientHeaders,
      "X-Client-Version": version,
      "Content-Type": "application/json",
    });
    if (auth) headers.set("Authorization", `Bearer ${auth}`);
    return fetch(`${url}/v1/invites/claim`, {
      method: "POST",
      headers,
      body: JSON.stringify(body),
    });
  }

  async function joinerWithAuth() {
    const id = await newProfile();
    return { id, auth: await signFor(id) };
  }

  function activeMembers() {
    return prisma.familyMember.count({
      where: { family_id: familyId, status: "ACTIVE" },
    });
  }

  const asTyped = (token: string) =>
    token.toLowerCase().match(/.{4}/g)!.join("-").replace(/^(.)/, " $1");

  it("joins with a typed code once, then replays for the same user only", async () => {
    const token = await createInvite();
    const joiner = await joinerWithAuth();
    const joined = await claim(joiner.auth, { token: asTyped(token) });
    expect(joined.status).toBe(201);
    const family = { id: familyId, name: "Claim family", role: "MEMBER" };
    expect(await joined.json()).toEqual(family);

    const members = await fetch(`${url}/v1/families/${familyId}/members`, {
      headers: { ...clientHeaders, Authorization: `Bearer ${joiner.auth}` },
    });
    expect(members.status).toBe(200);
    expect(
      (
        await prisma.familyInvite.findFirstOrThrow({
          where: { family_id: familyId },
        })
      ).used_at
    ).toBeInstanceOf(Date);

    const replay = await claim(joiner.auth, { token });
    expect(replay.status).toBe(200);
    expect(await replay.json()).toEqual(family);

    const other = await joinerWithAuth();
    const reused = await claim(other.auth, { token });
    expect(reused.status).toBe(410);
    expect(await reused.json()).toEqual(unavailable);
    expect(await activeMembers()).toBe(2);
  });

  it("lets exactly one of several racing users join with one token", async () => {
    const token = await createInvite();
    const joiners = await Promise.all(
      Array.from({ length: 5 }, joinerWithAuth)
    );
    const responses = await Promise.all(
      joiners.map(({ auth }) => claim(auth, { token }))
    );
    expect(responses.map(({ status }) => status).sort()).toEqual([
      201, 410, 410, 410, 410,
    ]);
    expect(await activeMembers()).toBe(2);
  });

  it("creates one membership when the same user double-taps", async () => {
    const token = await createInvite();
    const joiner = await joinerWithAuth();
    const responses = await Promise.all(
      Array.from({ length: 4 }, () => claim(joiner.auth, { token }))
    );
    expect(responses.map(({ status }) => status).sort()).toEqual([
      200, 200, 200, 201,
    ]);
    expect(await activeMembers()).toBe(2);
  });

  it.each([
    ["expired", { expires_at: new Date(Date.now() - 1_000) }],
    ["revoked", { revoked_at: new Date() }],
    ["used", { used_at: new Date() }],
  ])("refuses a %s invite with the generic error", async (_, data) => {
    const token = await createInvite();
    await prisma.familyInvite.updateMany({
      where: { family_id: familyId },
      data,
    });
    const joiner = await joinerWithAuth();
    const response = await claim(joiner.auth, { token });
    expect(response.status).toBe(410);
    expect(await response.json()).toEqual(unavailable);
    expect(await activeMembers()).toBe(1);
  });

  it("refuses an unknown token with the same error", async () => {
    const joiner = await joinerWithAuth();
    const response = await claim(joiner.auth, { token: "ZZZZZZZZZZZZZZZZ" });
    expect(response.status).toBe(410);
    expect(await response.json()).toEqual(unavailable);
  });

  it("answers an active member without consuming the invite", async () => {
    const token = await createInvite();
    const response = await claim(await signFor(ownerId), { token });
    expect(response.status).toBe(200);
    expect(await response.json()).toMatchObject({ role: "OWNER" });
    expect(
      await prisma.familyInvite.count({
        where: { family_id: familyId, used_at: null },
      })
    ).toBe(1);
  });

  it("lets a removed member rejoin as MEMBER", async () => {
    const joiner = await joinerWithAuth();
    await prisma.familyMember.create({
      data: {
        family_id: familyId,
        user_id: joiner.id,
        role: "MEMBER",
        status: "INACTIVE",
      },
    });
    const response = await claim(joiner.auth, { token: await createInvite() });
    expect(response.status).toBe(201);
    expect(await activeMembers()).toBe(2);
  });

  it("validates input, requires an Auth Session and the minimum app version", async () => {
    const joiner = await joinerWithAuth();
    for (const body of [null, [], {}, { token: 1 }, { token: "SHORT" }]) {
      const response = await claim(joiner.auth, body);
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        code: "VALIDATION_FAILED",
        message: "Validation failed",
      });
    }
    const token = await createInvite();
    expect((await claim(undefined, { token })).status).toBe(401);
    expect((await claim(joiner.auth, { token }, "1.0.0")).status).toBe(426);
    expect(await activeMembers()).toBe(1);
  });

  it("publishes the claim contract in Swagger", () => {
    const operation = createApiDocument(app).paths["/v1/invites/claim"]?.post;
    expect(operation?.security).toEqual([{ bearer: [] }]);
    expect(Object.keys(operation?.responses ?? {})).toEqual([
      "200",
      "201",
      "400",
      "401",
      "410",
      "426",
    ]);
  });

  it("lets the Owner revoke an invite so it can no longer be claimed", async () => {
    const { id, token } = await issueInvite();
    const owner = await signFor(ownerId);
    expect((await revoke(owner, id)).status).toBe(204);
    expect((await revoke(owner, id)).status).toBe(204);
    const joiner = await joinerWithAuth();
    const response = await claim(joiner.auth, { token });
    expect(response.status).toBe(410);
    expect(await response.json()).toEqual(unavailable);
    expect(await activeMembers()).toBe(1);
  });

  it("refuses revocation by a Member, an outsider or through another Family", async () => {
    const { id, token } = await issueInvite();
    const member = await joinerWithAuth();
    expect(
      (await claim(member.auth, { token: await createInvite() })).status
    ).toBe(201);
    const forbidden = await revoke(member.auth, id);
    expect(forbidden.status).toBe(403);
    expect(await forbidden.json()).toEqual({
      code: "FORBIDDEN",
      message: "Family Owner required",
    });

    const outsider = await joinerWithAuth();
    const outsiderFamily = crypto.randomUUID();
    await prisma.family.create({
      data: {
        id: outsiderFamily,
        name: "Outsider family",
        family_members: { create: { user_id: outsider.id, role: "OWNER" } },
      },
    });
    for (const response of [
      await revoke(outsider.auth, id),
      await revoke(outsider.auth, id, outsiderFamily),
      await revoke(await signFor(ownerId), crypto.randomUUID()),
    ]) {
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual({
        code: "NOT_FOUND",
        message: "Not found",
      });
    }
    expect((await revoke(outsider.auth, "bad-id")).status).toBe(400);
    expect(
      await prisma.familyInvite.count({
        where: { family_id: familyId, revoked_at: { not: null } },
      })
    ).toBe(0);
    expect((await claim(outsider.auth, { token })).status).toBe(201);
  });
});
