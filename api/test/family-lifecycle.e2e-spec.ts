import { mkdir, writeFile, access } from "node:fs/promises";
import path from "node:path";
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
import { ChatRepository } from "../src/modules/chat/application/chat.repository.js";
import { FamilyCleanupWorker } from "../src/modules/family/infrastructure/family-cleanup.worker.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

const SECRET = "issue-30-test-secret";
const notFound = { code: "NOT_FOUND", message: "Not found" };

describe("Family lifecycle API with PostgreSQL", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let fixture: {
    familyId: string;
    otherFamilyId: string;
    ownerId: string;
    memberId: string;
    member2Id: string;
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
      member2Id: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
    };
    const profiles = [
      fixture.ownerId,
      fixture.memberId,
      fixture.member2Id,
      fixture.outsiderId,
    ];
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
          family_id: fixture.familyId,
          user_id: fixture.member2Id,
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
    await prisma.familyCleanupTask.deleteMany({
      where: { family_id: { in: [fixture.familyId, fixture.otherFamilyId] } },
    });
    await prisma.family.deleteMany({
      where: { id: { in: [fixture.familyId, fixture.otherFamilyId] } },
    });
    await prisma.profile.deleteMany({
      where: {
        id: {
          in: [
            fixture.ownerId,
            fixture.memberId,
            fixture.member2Id,
            fixture.outsiderId,
          ],
        },
      },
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

  function request(
    method: string,
    path: string,
    token?: string,
    body?: unknown
  ) {
    const headers = new Headers(clientHeaders);
    if (token) headers.set("Authorization", `Bearer ${token}`);
    if (body !== undefined) headers.set("Content-Type", "application/json");
    return fetch(`${url}/v1/families${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  const leave = (familyId: string, token?: string, body?: unknown) =>
    request("POST", `/${familyId}/leave`, token, body);
  const dissolve = (familyId: string, token?: string, body?: unknown) =>
    request("POST", `/${familyId}/dissolve`, token, body);
  const remove = (
    familyId: string,
    userId: string,
    token?: string,
    requestId: string = crypto.randomUUID()
  ) =>
    request("DELETE", `/${familyId}/members/${userId}`, token, { requestId });

  async function inviteTokenFor(ownerToken: string) {
    const response = await request(
      "POST",
      `/${fixture.familyId}/invites`,
      ownerToken,
      {}
    );
    expect(response.status).toBe(201);
    return (await response.json()).token as string;
  }

  function claimInvite(token: string, inviteToken: string) {
    return fetch(`${url}/v1/invites/claim`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ token: inviteToken }),
    });
  }

  async function seedShare(ownerId: string, recipients: string[] = []) {
    return prisma.locationShare.create({
      data: {
        owner_user_id: ownerId,
        family_id: fixture.familyId,
        command_id: crypto.randomUUID(),
        expires_at: new Date(Date.now() + 60_000),
        recipients: recipients.length
          ? { create: recipients.map((r) => ({ recipient_user_id: r })) }
          : undefined,
      },
    });
  }

  async function seedDirectConversation() {
    const conversation = await prisma.conversation.create({
      data: {
        family_id: fixture.familyId,
        type: "DIRECT",
        direct_pair_key: [fixture.memberId, fixture.ownerId].sort().join(":"),
        members: {
          create: [{ user_id: fixture.ownerId }, { user_id: fixture.memberId }],
        },
      },
    });
    return conversation;
  }

  const membership = (userId: string, familyId = fixture.familyId) =>
    prisma.familyMember.findUnique({
      where: { family_id_user_id: { family_id: familyId, user_id: userId } },
      select: { role: true, status: true },
    });

  it("member leave revokes shares, recipients and conversations, then replays idempotently", async () => {
    const memberShare = await seedShare(fixture.memberId);
    const ownerShare = await seedShare(fixture.ownerId, [fixture.memberId]);
    const direct = await seedDirectConversation();
    const member = await signFor(fixture.memberId);
    const requestId = crypto.randomUUID();

    const response = await leave(fixture.familyId, member, { requestId });
    expect(response.status).toBe(204);
    expect(await response.text()).toBe("");

    expect(await membership(fixture.memberId)).toMatchObject({
      status: "INACTIVE",
    });
    // Mutation guard: deleting the revocation port call would fail these.
    expect(
      await prisma.locationShare.findUnique({
        where: { id: memberShare.id },
        select: { state: true, revoked_at: true },
      })
    ).toMatchObject({ state: "STOPPED" });
    expect(
      (
        await prisma.locationShare.findUnique({
          where: { id: memberShare.id },
          select: { revoked_at: true },
        })
      )?.revoked_at
    ).not.toBeNull();
    expect(
      await prisma.locationShareRecipient.count({
        where: {
          share_id: ownerShare.id,
          recipient_user_id: fixture.memberId,
        },
      })
    ).toBe(0);
    expect(
      await prisma.conversationMember.findUnique({
        where: {
          conversation_id_user_id: {
            conversation_id: direct.id,
            user_id: fixture.memberId,
          },
        },
        select: { left_at: true },
      })
    ).toMatchObject({ left_at: expect.any(Date) });
    expect(
      await prisma.familyCleanupTask.count({
        where: {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
          kind: "REALTIME_EVICT",
          completed_at: null,
        },
      })
    ).toBe(1);
    expect(
      await prisma.familyLifecycleCommand.count({
        where: { profile_id: fixture.memberId, request_id: requestId },
      })
    ).toBe(1);

    // Protected reads fail for the revoked member.
    expect((await request("GET", `/${fixture.familyId}`, member)).status).toBe(
      404
    );
    expect(await (await request("GET", "", member)).json()).toEqual([]);

    // Same-request replay; changed payload conflicts; new request is 404.
    expect((await leave(fixture.familyId, member, { requestId })).status).toBe(
      204
    );
    const conflict = await leave(fixture.familyId, member, {
      requestId,
      transferToUserId: fixture.member2Id,
    });
    expect(conflict.status).toBe(409);
    expect(await conflict.json()).toMatchObject({
      code: "REQUEST_ID_CONFLICT",
    });
    expect(
      (
        await leave(fixture.familyId, member, {
          requestId: crypto.randomUUID(),
        })
      ).status
    ).toBe(404);
  });

  it("group chat access stops immediately after leave", async () => {
    const group = await prisma.conversation.create({
      data: {
        family_id: fixture.familyId,
        type: "GROUP",
        group_family_id: fixture.familyId,
      },
    });
    const member = await signFor(fixture.memberId);
    const before = await fetch(`${url}/v1/conversations/${group.id}/messages`, {
      headers: { ...clientHeaders, Authorization: `Bearer ${member}` },
    });
    expect(before.status).toBe(200);
    await leave(fixture.familyId, member, { requestId: crypto.randomUUID() });
    const after = await fetch(`${url}/v1/conversations/${group.id}/messages`, {
      headers: { ...clientHeaders, Authorization: `Bearer ${member}` },
    });
    expect(after.status).toBe(404);
    expect(await after.json()).toEqual(notFound);
  });

  it("member leave with transferToUserId is 400 and changes nothing", async () => {
    const member = await signFor(fixture.memberId);
    const response = await leave(fixture.familyId, member, {
      requestId: crypto.randomUUID(),
      transferToUserId: fixture.member2Id,
    });
    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({
      code: "INVALID_OWNER_TRANSFER",
    });
    expect(await membership(fixture.memberId)).toMatchObject({
      status: "ACTIVE",
    });
  });

  it("owner without a valid target gets 409 OWNER_MUST_TRANSFER_OR_DISSOLVE", async () => {
    const owner = await signFor(fixture.ownerId);
    for (const transferToUserId of [
      undefined,
      fixture.ownerId,
      fixture.outsiderId,
      crypto.randomUUID(),
    ]) {
      const response = await leave(fixture.familyId, owner, {
        requestId: crypto.randomUUID(),
        transferToUserId,
      });
      expect(response.status).toBe(409);
      expect(await response.json()).toMatchObject({
        code: "OWNER_MUST_TRANSFER_OR_DISSOLVE",
      });
    }
    expect(await membership(fixture.ownerId)).toMatchObject({
      role: "OWNER",
      status: "ACTIVE",
    });
  });

  it("owner transfer-and-leave promotes exactly one new Owner in one transaction", async () => {
    const ownerShare = await seedShare(fixture.ownerId);
    const owner = await signFor(fixture.ownerId);
    const requestId = crypto.randomUUID();
    const response = await leave(fixture.familyId, owner, {
      requestId,
      transferToUserId: fixture.memberId,
    });
    expect(response.status).toBe(204);
    expect(await membership(fixture.memberId)).toEqual({
      role: "OWNER",
      status: "ACTIVE",
    });
    expect(await membership(fixture.ownerId)).toMatchObject({
      status: "INACTIVE",
    });
    expect(
      await prisma.familyMember.count({
        where: {
          family_id: fixture.familyId,
          role: "OWNER",
          status: "ACTIVE",
        },
      })
    ).toBe(1);
    expect(
      await prisma.locationShare.findUnique({
        where: { id: ownerShare.id },
        select: { state: true },
      })
    ).toEqual({ state: "STOPPED" });
    expect(
      (
        await leave(fixture.familyId, owner, {
          requestId,
          transferToUserId: fixture.memberId,
        })
      ).status
    ).toBe(204);
  });

  it("actor identity always comes from the JWT, never the body", async () => {
    const member = await signFor(fixture.memberId);
    const response = await leave(fixture.familyId, member, {
      requestId: crypto.randomUUID(),
      profileId: fixture.ownerId,
      userId: fixture.ownerId,
    });
    expect(response.status).toBe(204);
    expect(await membership(fixture.memberId)).toMatchObject({
      status: "INACTIVE",
    });
    expect(await membership(fixture.ownerId)).toMatchObject({
      role: "OWNER",
      status: "ACTIVE",
    });
  });

  it("outsider gets the protected 404 from leave, dissolve and remove", async () => {
    const outsider = await signFor(fixture.outsiderId);
    for (const response of [
      await leave(fixture.familyId, outsider, {
        requestId: crypto.randomUUID(),
      }),
      await dissolve(fixture.familyId, outsider, {
        requestId: crypto.randomUUID(),
      }),
      await remove(fixture.familyId, fixture.memberId, outsider),
      await leave(crypto.randomUUID(), outsider, {
        requestId: crypto.randomUUID(),
      }),
    ]) {
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(notFound);
    }
    expect(await membership(fixture.memberId)).toMatchObject({
      status: "ACTIVE",
    });
  });

  it("owner dissolve cascades, retains command and creation history, and replays after deletion", async () => {
    const mediaDir = path.resolve(process.cwd(), "var/media");
    await mkdir(mediaDir, { recursive: true });
    const storagePath = `lifecycle-${crypto.randomUUID()}.jpg`;
    await writeFile(path.join(mediaDir, storagePath), "fake-media");
    await prisma.mediaObject.create({
      data: {
        family_id: fixture.familyId,
        uploader_id: fixture.ownerId,
        storage_path: storagePath,
        mime_type: "image/jpeg",
        size_bytes: 10,
      },
    });
    await seedShare(fixture.memberId);
    await seedDirectConversation();
    const creationRequestId = crypto.randomUUID();
    await prisma.familyCreateRequest.create({
      data: {
        profile_id: fixture.ownerId,
        request_id: creationRequestId,
        original_name: "Test family",
        family_id: fixture.familyId,
      },
    });
    const owner = await signFor(fixture.ownerId);
    const requestId = crypto.randomUUID();

    expect(
      (await dissolve(fixture.familyId, owner, { requestId })).status
    ).toBe(204);
    expect(
      await prisma.family.findUnique({ where: { id: fixture.familyId } })
    ).toBeNull();
    expect(
      await prisma.mediaObject.count({
        where: { family_id: fixture.familyId },
      })
    ).toBe(0);
    const retained = await prisma.familyCreateRequest.findUnique({
      where: {
        profile_id_request_id: {
          profile_id: fixture.ownerId,
          request_id: creationRequestId,
        },
      },
    });
    expect(retained?.family_id).toBeNull();
    expect(retained?.original_name).toBe("Test family");
    expect(
      await prisma.familyCleanupTask.count({
        where: { family_id: fixture.familyId, kind: "MEDIA_DELETE" },
      })
    ).toBe(1);
    expect(
      await prisma.familyCleanupTask.count({
        where: { family_id: fixture.familyId, kind: "REALTIME_EVICT" },
      })
    ).toBe(3);

    // Cleanup worker finishes the durable tasks; rerunning is harmless.
    const worker = app.get(FamilyCleanupWorker);
    await worker.processDue(50);
    await expect(access(path.join(mediaDir, storagePath))).rejects.toThrow();
    expect(
      await prisma.familyCleanupTask.count({
        where: { family_id: fixture.familyId, completed_at: null },
      })
    ).toBe(0);
    await worker.processDue(50);

    // Original request replays; a new dissolve request is 404.
    expect(
      (await dissolve(fixture.familyId, owner, { requestId })).status
    ).toBe(204);
    expect(
      (
        await dissolve(fixture.familyId, owner, {
          requestId: crypto.randomUUID(),
        })
      ).status
    ).toBe(404);
  });

  it("member dissolve is forbidden and changes nothing", async () => {
    const member = await signFor(fixture.memberId);
    const response = await dissolve(fixture.familyId, member, {
      requestId: crypto.randomUUID(),
    });
    expect(response.status).toBe(403);
    expect(await response.json()).toMatchObject({ code: "FORBIDDEN" });
    expect(
      await prisma.family.findUnique({ where: { id: fixture.familyId } })
    ).not.toBeNull();
  });

  it("owner remove revokes the member; guards protect owner, self, inactive and outsider targets", async () => {
    const memberShare = await seedShare(fixture.memberId);
    const direct = await seedDirectConversation();
    const owner = await signFor(fixture.ownerId);
    const member = await signFor(fixture.memberId);

    const forbidden = await remove(fixture.familyId, fixture.member2Id, member);
    expect(forbidden.status).toBe(403);

    const selfRemove = await remove(fixture.familyId, fixture.ownerId, owner);
    expect(selfRemove.status).toBe(400);
    expect(await selfRemove.json()).toMatchObject({
      code: "INVALID_MEMBER_REMOVAL",
    });

    const removeRequestId = crypto.randomUUID();
    expect(
      (await remove(fixture.familyId, fixture.memberId, owner, removeRequestId))
        .status
    ).toBe(204);
    expect(await membership(fixture.memberId)).toMatchObject({
      status: "INACTIVE",
    });
    expect(
      await prisma.locationShare.findUnique({
        where: { id: memberShare.id },
        select: { state: true },
      })
    ).toEqual({ state: "STOPPED" });
    expect(
      await prisma.conversationMember.findUnique({
        where: {
          conversation_id_user_id: {
            conversation_id: direct.id,
            user_id: fixture.memberId,
          },
        },
        select: { left_at: true },
      })
    ).toMatchObject({ left_at: expect.any(Date) });
    // Same-request replay returns 204; a changed target conflicts.
    expect(
      (await remove(fixture.familyId, fixture.memberId, owner, removeRequestId))
        .status
    ).toBe(204);
    const conflict = await remove(
      fixture.familyId,
      fixture.member2Id,
      owner,
      removeRequestId
    );
    expect(conflict.status).toBe(409);
    expect(await conflict.json()).toMatchObject({
      code: "REQUEST_ID_CONFLICT",
    });
    // A new request against the inactive membership is the protected 404.
    expect(
      (await remove(fixture.familyId, fixture.memberId, owner)).status
    ).toBe(404);
    expect(
      (await remove(fixture.familyId, fixture.outsiderId, owner)).status
    ).toBe(404);
  });

  it("rejoin reactivates as MEMBER without reopening the archived direct conversation", async () => {
    const direct = await seedDirectConversation();
    const member = await signFor(fixture.memberId);
    await leave(fixture.familyId, member, { requestId: crypto.randomUUID() });

    const owner = await signFor(fixture.ownerId);
    const inviteResponse = await request(
      "POST",
      `/${fixture.familyId}/invites`,
      owner,
      {}
    );
    expect(inviteResponse.status).toBe(201);
    const { token } = await inviteResponse.json();
    const claim = await fetch(`${url}/v1/invites/claim`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${member}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ token }),
    });
    expect(claim.status).toBe(201);
    expect(await claim.json()).toMatchObject({ role: "MEMBER" });
    expect(await membership(fixture.memberId)).toEqual({
      role: "MEMBER",
      status: "ACTIVE",
    });
    expect(
      await prisma.familyMember.count({
        where: { user_id: fixture.memberId, status: "ACTIVE" },
      })
    ).toBe(1);
    expect(
      await prisma.conversationMember.findUnique({
        where: {
          conversation_id_user_id: {
            conversation_id: direct.id,
            user_id: fixture.memberId,
          },
        },
        select: { left_at: true },
      })
    ).toMatchObject({ left_at: expect.any(Date) });
  });

  it("direct repository seam never reopens an archived thread and keys the next one fresh", async () => {
    const chat = app.get(ChatRepository);
    const archived = await seedDirectConversation();
    const member = await signFor(fixture.memberId);
    await leave(fixture.familyId, member, { requestId: crypto.randomUUID() });

    const fresh = await chat.findOrCreateDirect(
      fixture.familyId,
      fixture.ownerId,
      fixture.memberId
    );
    expect(fresh.id).not.toBe(archived.id);
    const freshRow = await prisma.conversation.findUnique({
      where: { id: fresh.id },
      select: { direct_pair_key: true },
    });
    const pair = [fixture.ownerId, fixture.memberId].sort().join(":");
    expect(freshRow?.direct_pair_key).toMatch(new RegExp(`^${pair}:`));
    // Archived thread stays archived; the fresh thread is returned again.
    expect(
      await prisma.conversationMember.findUnique({
        where: {
          conversation_id_user_id: {
            conversation_id: archived.id,
            user_id: fixture.memberId,
          },
        },
        select: { left_at: true },
      })
    ).toMatchObject({ left_at: expect.any(Date) });
    const again = await chat.findOrCreateDirect(
      fixture.familyId,
      fixture.memberId,
      fixture.ownerId
    );
    expect(again.id).toBe(fresh.id);

    // A pair with no history gets the plain pair key.
    const first = await chat.findOrCreateDirect(
      fixture.familyId,
      fixture.ownerId,
      fixture.member2Id
    );
    const firstRow = await prisma.conversation.findUnique({
      where: { id: first.id },
      select: { direct_pair_key: true },
    });
    expect(firstRow?.direct_pair_key).toBe(
      [fixture.ownerId, fixture.member2Id].sort().join(":")
    );
  });

  it("invite claim racing remove serializes on the Family lock without deadlock", async () => {
    const member = await signFor(fixture.memberId);
    await leave(fixture.familyId, member, { requestId: crypto.randomUUID() });
    const owner = await signFor(fixture.ownerId);
    const inviteToken = await inviteTokenFor(owner);

    const [claim, removed] = await Promise.all([
      claimInvite(member, inviteToken),
      remove(fixture.familyId, fixture.member2Id, owner),
    ]);
    expect(claim.status).toBe(201);
    expect(removed.status).toBe(204);
    expect(await membership(fixture.memberId)).toEqual({
      role: "MEMBER",
      status: "ACTIVE",
    });
    expect(await membership(fixture.member2Id)).toMatchObject({
      status: "INACTIVE",
    });
  });

  it("invite claim racing leave of the same profile leaves one consistent membership", async () => {
    const member = await signFor(fixture.memberId);
    await leave(fixture.familyId, member, { requestId: crypto.randomUUID() });
    const owner = await signFor(fixture.ownerId);
    const inviteToken = await inviteTokenFor(owner);

    const [claim, left] = await Promise.all([
      claimInvite(member, inviteToken),
      leave(fixture.familyId, member, { requestId: crypto.randomUUID() }),
    ]);
    // No deadlock error (500) in either order; the claim always lands.
    expect(claim.status).toBe(201);
    expect([204, 404]).toContain(left.status);
    const final = await membership(fixture.memberId);
    expect(final?.status).toBe(left.status === 204 ? "INACTIVE" : "ACTIVE");
    expect(
      await prisma.familyMember.count({
        where: { user_id: fixture.memberId, status: "ACTIVE" },
      })
    ).toBeLessThanOrEqual(1);
  });

  it("invite claim racing dissolve ends with the Family dissolved and no deadlock", async () => {
    const member = await signFor(fixture.memberId);
    await leave(fixture.familyId, member, { requestId: crypto.randomUUID() });
    const owner = await signFor(fixture.ownerId);
    const inviteToken = await inviteTokenFor(owner);

    const [claim, dissolved] = await Promise.all([
      claimInvite(member, inviteToken),
      dissolve(fixture.familyId, owner, { requestId: crypto.randomUUID() }),
    ]);
    expect(dissolved.status).toBe(204);
    expect([201, 404]).toContain(claim.status);
    expect(
      await prisma.family.findUnique({ where: { id: fixture.familyId } })
    ).toBeNull();
  });

  it("concurrent leaves and transfer-vs-dissolve leave exactly one consistent outcome", async () => {
    const member = await signFor(fixture.memberId);
    const outcomes = await Promise.all([
      leave(fixture.familyId, member, { requestId: crypto.randomUUID() }),
      leave(fixture.familyId, member, { requestId: crypto.randomUUID() }),
    ]);
    expect(outcomes.map(({ status }) => status).sort()).toEqual([204, 404]);
    expect(await membership(fixture.memberId)).toMatchObject({
      status: "INACTIVE",
    });

    const owner = await signFor(fixture.ownerId);
    const race = await Promise.all([
      leave(fixture.familyId, owner, {
        requestId: crypto.randomUUID(),
        transferToUserId: fixture.member2Id,
      }),
      dissolve(fixture.familyId, owner, {
        requestId: crypto.randomUUID(),
      }),
    ]);
    expect(race.map(({ status }) => status).sort()).toEqual([204, 404]);
    const family = await prisma.family.findUnique({
      where: { id: fixture.familyId },
    });
    if (family) {
      expect(
        await prisma.familyMember.count({
          where: {
            family_id: fixture.familyId,
            role: "OWNER",
            status: "ACTIVE",
          },
        })
      ).toBe(1);
    }
  });

  it("validates UUIDs and auth on lifecycle endpoints", async () => {
    const member = await signFor(fixture.memberId);
    for (const response of [
      await leave(fixture.familyId, member, { requestId: "not-a-uuid" }),
      await leave(fixture.familyId, member, {}),
      await dissolve(fixture.familyId, member, { requestId: "nope" }),
      await leave("bad-id", member, { requestId: crypto.randomUUID() }),
      await remove(fixture.familyId, "bad-id", member),
      await request(
        "DELETE",
        `/${fixture.familyId}/members/${fixture.memberId}`,
        member
      ),
    ]) {
      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "VALIDATION_FAILED",
      });
    }
    expect(
      (
        await leave(fixture.familyId, undefined, {
          requestId: crypto.randomUUID(),
        })
      ).status
    ).toBe(401);
  });

  it("publishes leave, dissolve and remove in Swagger", () => {
    const document = createApiDocument(app);
    const leaveOp = document.paths["/v1/families/{id}/leave"]?.post;
    const dissolveOp = document.paths["/v1/families/{id}/dissolve"]?.post;
    const removeOp =
      document.paths["/v1/families/{id}/members/{userId}"]?.delete;
    for (const operation of [leaveOp, dissolveOp, removeOp]) {
      expect(operation?.security).toEqual([{ bearer: [] }]);
      expect(operation?.responses).toHaveProperty("204");
      expect(operation?.responses).toHaveProperty("404");
    }
    expect(leaveOp?.requestBody).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/LeaveFamilyDto"
    );
    expect(dissolveOp?.requestBody).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/DissolveFamilyDto"
    );
    expect(removeOp?.requestBody).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/RemoveFamilyMemberDto"
    );
    expect(document.components?.schemas?.RemoveFamilyMemberDto).toMatchObject({
      required: ["requestId"],
    });
    expect(document.components?.schemas?.LeaveFamilyDto).toMatchObject({
      required: ["requestId"],
    });
  });
});
