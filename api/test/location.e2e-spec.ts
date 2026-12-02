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

const SECRET = "w2-t1-location-test-secret-at-least-32-bytes";

describe("Location Shares API with PostgreSQL (W2-T1)", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let fixture: {
    familyId: string;
    otherFamilyId: string;
    memberAId: string;
    memberBId: string;
    memberCId: string;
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
      memberAId: crypto.randomUUID(),
      memberBId: crypto.randomUUID(),
      memberCId: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
    };
    const profiles = [
      fixture.memberAId,
      fixture.memberBId,
      fixture.memberCId,
      fixture.outsiderId,
    ];
    await prisma.profile.createMany({
      data: profiles.map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "E2E location user",
      })),
    });
    await prisma.family.createMany({
      data: [
        { id: fixture.familyId, name: "Location test family" },
        { id: fixture.otherFamilyId, name: "Other family" },
      ],
    });
    await prisma.familyMember.createMany({
      data: [
        {
          family_id: fixture.familyId,
          user_id: fixture.memberAId,
          role: "OWNER",
        },
        {
          family_id: fixture.familyId,
          user_id: fixture.memberBId,
          role: "MEMBER",
        },
        {
          family_id: fixture.familyId,
          user_id: fixture.memberCId,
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
        id: { in: [fixture.familyId, fixture.otherFamilyId] },
      },
    });
    await prisma.profile.deleteMany({
      where: {
        id: {
          in: [
            fixture.memberAId,
            fixture.memberBId,
            fixture.memberCId,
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

  async function startShare(
    token: string,
    recipients?: string[]
  ): Promise<{ id: string }> {
    const res = await fetch(`${url}/v1/shares`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        familyId: fixture.familyId,
        recipients,
        expiry: new Date(Date.now() + 30 * 60_000).toISOString(),
        commandId: `cmd-${crypto.randomUUID()}`,
      }),
    });
    expect(res.status).toBe(201);
    return (await res.json()) as { id: string };
  }

  async function publishSample(token: string, shareId: string, seq = 1) {
    const res = await fetch(`${url}/v1/shares/${shareId}/location`, {
      method: "PUT",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        sampleId: `sample-${crypto.randomUUID()}`,
        seq,
        lat: 10.762622,
        lon: 106.660172,
        accuracy: 12,
        capturedAt: new Date().toISOString(),
      }),
    });
    expect(res.status).toBe(204);
  }

  function patchShare(token: string, shareId: string, body: unknown) {
    return fetch(`${url}/v1/shares/${shareId}`, {
      method: "PATCH",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(body),
    });
  }

  async function getFamilyLocations(token: string) {
    const res = await fetch(
      `${url}/v1/families/${fixture.familyId}/locations`,
      {
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${token}`,
        },
      }
    );
    expect(res.status).toBe(200);
    return (await res.json()) as {
      familyId: string;
      members: Array<{
        userId: string;
        shareId: string | null;
        lat: number | null;
        lon: number | null;
        freshness: string;
      }>;
    };
  }

  it("revokes access immediately when a recipient is removed via PATCH /shares/:id and supports switching to FAMILY", async () => {
    const tokenA = await signFor(fixture.memberAId);
    const tokenB = await signFor(fixture.memberBId);
    const tokenC = await signFor(fixture.memberCId);

    // A shares with B and C and publishes a sample
    const share = await startShare(tokenA, [
      fixture.memberBId,
      fixture.memberCId,
    ]);
    await publishSample(tokenA, share.id);

    // B and C both see A's location
    const beforeB = await getFamilyLocations(tokenB);
    expect(beforeB.members.map((m) => m.userId)).toContain(fixture.memberAId);
    const beforeC = await getFamilyLocations(tokenC);
    expect(beforeC.members.map((m) => m.userId)).toContain(fixture.memberAId);

    // A removes B via PATCH /v1/shares/:id
    const patchRes = await patchShare(tokenA, share.id, {
      visibilityMode: "RECIPIENTS",
      recipients: [fixture.memberCId],
    });
    expect(patchRes.status).toBe(200);
    const patchBody = (await patchRes.json()) as {
      visibilityMode: string;
      recipients: string[];
    };
    expect(patchBody.visibilityMode).toBe("RECIPIENTS");
    expect(patchBody.recipients).toEqual([fixture.memberCId]);

    // B immediately loses access; C still sees A's location
    const afterB = await getFamilyLocations(tokenB);
    expect(afterB.members.map((m) => m.userId)).not.toContain(
      fixture.memberAId
    );
    const afterC = await getFamilyLocations(tokenC);
    expect(afterC.members.map((m) => m.userId)).toContain(fixture.memberAId);

    // A switches to FAMILY mode → B sees A again
    const familyRes = await patchShare(tokenA, share.id, {
      visibilityMode: "FAMILY",
    });
    expect(familyRes.status).toBe(200);
    const familyBody = (await familyRes.json()) as {
      visibilityMode: string;
      recipients: string[];
    };
    expect(familyBody.visibilityMode).toBe("FAMILY");
    expect(familyBody.recipients).toEqual([]);

    const afterFamilyB = await getFamilyLocations(tokenB);
    expect(afterFamilyB.members.map((m) => m.userId)).toContain(
      fixture.memberAId
    );
  });

  it("returns 404 when outsider or non-owner calls PATCH /shares/:id", async () => {
    const tokenA = await signFor(fixture.memberAId);
    const tokenB = await signFor(fixture.memberBId);
    const tokenOutsider = await signFor(fixture.outsiderId);

    const share = await startShare(tokenA);

    const outsiderRes = await patchShare(tokenOutsider, share.id, {
      visibilityMode: "FAMILY",
    });
    expect(outsiderRes.status).toBe(404);

    const nonOwnerRes = await patchShare(tokenB, share.id, {
      visibilityMode: "FAMILY",
    });
    expect(nonOwnerRes.status).toBe(404);
  });

  it("returns 404 when updating with a recipientId outside the family", async () => {
    const tokenA = await signFor(fixture.memberAId);
    const share = await startShare(tokenA, [fixture.memberBId]);

    const res = await patchShare(tokenA, share.id, {
      visibilityMode: "RECIPIENTS",
      recipients: [fixture.memberBId, fixture.outsiderId],
    });
    expect(res.status).toBe(404);
  });

  it("returns 410 when updating a stopped share and 400 on invalid payload", async () => {
    const tokenA = await signFor(fixture.memberAId);
    const share = await startShare(tokenA);

    const badRes = await patchShare(tokenA, share.id, {
      visibilityMode: "RECIPIENTS",
      recipients: [],
    });
    expect(badRes.status).toBe(400);

    const stopRes = await fetch(`${url}/v1/shares/${share.id}/stop`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${tokenA}`,
      },
    });
    expect(stopRes.status).toBe(204);

    const goneRes = await patchShare(tokenA, share.id, {
      visibilityMode: "FAMILY",
    });
    expect(goneRes.status).toBe(410);
  });

  it("preserves recipient revocation across concurrent PATCH updates when recipients is omitted", async () => {
    const tokenA = await signFor(fixture.memberAId);
    const tokenB = await signFor(fixture.memberBId);
    const tokenC = await signFor(fixture.memberCId);

    const share = await startShare(tokenA, [
      fixture.memberBId,
      fixture.memberCId,
    ]);

    const [revokeRes, keepModeRes] = await Promise.all([
      patchShare(tokenA, share.id, {
        visibilityMode: "RECIPIENTS",
        recipients: [fixture.memberCId],
      }),
      patchShare(tokenA, share.id, {
        visibilityMode: "RECIPIENTS",
      }),
    ]);

    expect(revokeRes.status).toBe(200);
    expect(keepModeRes.status).toBe(200);

    const afterB = await getFamilyLocations(tokenB);
    expect(afterB.members.map((m) => m.userId)).not.toContain(
      fixture.memberAId
    );

    const afterC = await getFamilyLocations(tokenC);
    expect(afterC.members.map((m) => m.userId)).toContain(fixture.memberAId);
  });

  it("returns 400 VALIDATION_FAILED when recipients is null", async () => {
    const tokenA = await signFor(fixture.memberAId);
    const share = await startShare(tokenA, [fixture.memberBId]);

    const res = await patchShare(tokenA, share.id, {
      visibilityMode: "RECIPIENTS",
      recipients: null,
    });
    expect(res.status).toBe(400);
    const body = (await res.json()) as { code: string };
    expect(body.code).toBe("VALIDATION_FAILED");
  });

  it("returns 404 when share owner's family membership is inactive", async () => {
    const tokenA = await signFor(fixture.memberAId);
    const share = await startShare(tokenA);

    await prisma.familyMember.update({
      where: {
        family_id_user_id: {
          family_id: fixture.familyId,
          user_id: fixture.memberAId,
        },
      },
      data: { status: "INACTIVE" },
    });

    const res = await patchShare(tokenA, share.id, {
      visibilityMode: "FAMILY",
    });
    expect(res.status).toBe(404);
  });
});
