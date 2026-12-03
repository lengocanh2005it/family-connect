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

const SECRET = "w2-t4-t5-moments-test-secret-at-least-32-bytes";

describe("Moments & Comments API with PostgreSQL (W2-T4/T5)", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let fixture: {
    familyId: string;
    otherFamilyId: string;
    authorId: string;
    memberId: string;
    outsiderId: string;
    mediaId: string;
  };
  const signer = new JwtService({ secret: SECRET });
  const previousSecret = process.env.JWT_SECRET;
  const previousMinimum = process.env.MIN_SUPPORTED_APP_VERSION;
  const clientHeaders = {
    "X-Client-Platform": "android",
    "X-Client-Version": "2.0.0",
  };

  async function authHeaders(userId: string) {
    const session = await prisma.authSession.create({
      data: {
        profile_id: userId,
        expires_at: new Date(Date.now() + 60_000),
      },
    });
    const token = await signer.signAsync(
      { sub: userId, sid: session.id },
      { expiresIn: 60 }
    );
    return {
      ...clientHeaders,
      Authorization: `Bearer ${token}`,
    };
  }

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
      authorId: crypto.randomUUID(),
      memberId: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
      mediaId: crypto.randomUUID(),
    };
    const profiles = [fixture.authorId, fixture.memberId, fixture.outsiderId];
    await prisma.profile.createMany({
      data: profiles.map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "E2E moments user",
      })),
    });
    await prisma.family.createMany({
      data: [
        { id: fixture.familyId, name: "Moments test family" },
        { id: fixture.otherFamilyId, name: "Other family" },
      ],
    });
    await prisma.familyMember.createMany({
      data: [
        {
          family_id: fixture.familyId,
          user_id: fixture.authorId,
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
    await prisma.mediaObject.create({
      data: {
        id: fixture.mediaId,
        family_id: fixture.familyId,
        uploader_id: fixture.authorId,
        storage_path: `${fixture.familyId}/${fixture.mediaId}.jpg`,
        mime_type: "image/jpeg",
        size_bytes: 1024,
      },
    });
  });

  afterEach(async () => {
    await prisma.family.deleteMany({
      where: {
        id: { in: [fixture.familyId, fixture.otherFamilyId] },
      },
    });
    await prisma.profile.deleteMany({
      where: {
        id: { in: [fixture.authorId, fixture.memberId, fixture.outsiderId] },
      },
    });
  });

  it("enforces outsider 404 across all moment and comment endpoints", async () => {
    const createRes = await fetch(
      `${url}/v1/families/${fixture.familyId}/moments`,
      {
        method: "POST",
        headers: {
          ...(await authHeaders(fixture.authorId)),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Family dinner",
        }),
      }
    );
    expect(createRes.status).toBe(201);
    const moment = (await createRes.json()) as { id: string };

    const commentRes = await fetch(`${url}/v1/moments/${moment.id}/comments`, {
      method: "POST",
      headers: {
        ...(await authHeaders(fixture.memberId)),
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ body: "Looks delicious!" }),
    });
    expect(commentRes.status).toBe(201);
    const comment = (await commentRes.json()) as { id: string };

    const outsiderHeaders = await authHeaders(fixture.outsiderId);

    const outsiderRequests = await Promise.all([
      fetch(`${url}/v1/families/${fixture.familyId}/moments`, {
        method: "POST",
        headers: { ...outsiderHeaders, "Content-Type": "application/json" },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Intruder post",
        }),
      }),
      fetch(`${url}/v1/families/${fixture.familyId}/moments`, {
        headers: outsiderHeaders,
      }),
      fetch(`${url}/v1/moments/${moment.id}`, {
        method: "PATCH",
        headers: { ...outsiderHeaders, "Content-Type": "application/json" },
        body: JSON.stringify({ caption: "Tampered" }),
      }),
      fetch(`${url}/v1/moments/${moment.id}`, {
        method: "DELETE",
        headers: outsiderHeaders,
      }),
      fetch(`${url}/v1/moments/${moment.id}/comments`, {
        method: "POST",
        headers: { ...outsiderHeaders, "Content-Type": "application/json" },
        body: JSON.stringify({ body: "Intruder comment" }),
      }),
      fetch(`${url}/v1/moments/${moment.id}/comments`, {
        headers: outsiderHeaders,
      }),
      fetch(`${url}/v1/comments/${comment.id}`, {
        method: "PATCH",
        headers: { ...outsiderHeaders, "Content-Type": "application/json" },
        body: JSON.stringify({ body: "Tampered comment" }),
      }),
      fetch(`${url}/v1/comments/${comment.id}`, {
        method: "DELETE",
        headers: outsiderHeaders,
      }),
    ]);

    for (const res of outsiderRequests) {
      expect(res.status).toBe(404);
    }

    // Also verify inactive member receives 404
    await prisma.familyMember.updateMany({
      where: { family_id: fixture.familyId, user_id: fixture.memberId },
      data: { status: "INACTIVE" },
    });

    const leftMemberMomentPatch = await fetch(
      `${url}/v1/moments/${moment.id}`,
      {
        method: "PATCH",
        headers: {
          ...(await authHeaders(fixture.memberId)),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ caption: "Left member edit" }),
      }
    );
    expect(leftMemberMomentPatch.status).toBe(404);

    const leftMemberCommentPatch = await fetch(
      `${url}/v1/comments/${comment.id}`,
      {
        method: "PATCH",
        headers: {
          ...(await authHeaders(fixture.memberId)),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "Left member edit" }),
      }
    );
    expect(leftMemberCommentPatch.status).toBe(404);
  });

  it("rejects clearing caption on text-only moment and allows it on media moment", async () => {
    const textRes = await fetch(
      `${url}/v1/families/${fixture.familyId}/moments`,
      {
        method: "POST",
        headers: {
          ...(await authHeaders(fixture.authorId)),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Text-only post",
        }),
      }
    );
    expect(textRes.status).toBe(201);
    const textMoment = (await textRes.json()) as { id: string };

    const clearTextCaption = await fetch(`${url}/v1/moments/${textMoment.id}`, {
      method: "PATCH",
      headers: {
        ...(await authHeaders(fixture.authorId)),
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ caption: "   " }),
    });
    expect(clearTextCaption.status).toBe(400);

    const mediaRes = await fetch(
      `${url}/v1/families/${fixture.familyId}/moments`,
      {
        method: "POST",
        headers: {
          ...(await authHeaders(fixture.authorId)),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Photo post",
          mediaIds: [fixture.mediaId],
        }),
      }
    );
    expect(mediaRes.status).toBe(201);
    const mediaMoment = (await mediaRes.json()) as { id: string };

    const clearMediaCaption = await fetch(
      `${url}/v1/moments/${mediaMoment.id}`,
      {
        method: "PATCH",
        headers: {
          ...(await authHeaders(fixture.authorId)),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ caption: null }),
      }
    );
    expect(clearMediaCaption.status).toBe(200);
    const updatedMediaMoment = (await clearMediaCaption.json()) as {
      caption: string | null;
    };
    expect(updatedMediaMoment.caption).toBeNull();
  });

  it("returns 400 VALIDATION_FAILED when listing with a non-UUID cursor ID", async () => {
    const createRes = await fetch(
      `${url}/v1/families/${fixture.familyId}/moments`,
      {
        method: "POST",
        headers: {
          ...(await authHeaders(fixture.authorId)),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Cursor check",
        }),
      }
    );
    expect(createRes.status).toBe(201);
    const moment = (await createRes.json()) as { id: string };

    const badCursor = Buffer.from(
      JSON.stringify({ t: "2026-12-02T10:00:00.000Z", id: "invalid" }),
      "utf8"
    ).toString("base64url");

    const momentsListRes = await fetch(
      `${url}/v1/families/${fixture.familyId}/moments?cursor=${badCursor}`,
      { headers: await authHeaders(fixture.authorId) }
    );
    expect(momentsListRes.status).toBe(400);

    const commentsListRes = await fetch(
      `${url}/v1/moments/${moment.id}/comments?cursor=${badCursor}`,
      { headers: await authHeaders(fixture.authorId) }
    );
    expect(commentsListRes.status).toBe(400);
  });
});
