import { JwtService } from "@nestjs/jwt";
import { DocumentBuilder, SwaggerModule } from "@nestjs/swagger";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { configureApp } from "../src/configure-app.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

const SECRET = "w1-n5-test-secret";
const notFound = { code: "NOT_FOUND", message: "Not found" };

describe("GET /v1/families/:id", () => {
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
    process.env.JWT_SECRET = previousSecret;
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
          status: "ACTIVE",
        },
        {
          family_id: fixture.familyId,
          user_id: fixture.memberId,
          role: "MEMBER",
          status: "ACTIVE",
        },
        {
          family_id: fixture.otherFamilyId,
          user_id: fixture.outsiderId,
          role: "MEMBER",
          status: "ACTIVE",
        },
      ],
    });
  });

  afterEach(async () => {
    await prisma.family.deleteMany({
      where: { id: { in: [fixture.familyId, fixture.otherFamilyId] } },
    });
    await prisma.profile.deleteMany({
      where: {
        id: {
          in: [fixture.ownerId, fixture.memberId, fixture.outsiderId],
        },
      },
    });
  });

  async function getFamily(familyId: string, profileId?: string) {
    const headers = profileId
      ? {
          Authorization: `Bearer ${await signer.signAsync({ sub: profileId })}`,
        }
      : undefined;
    return fetch(`${url}/v1/families/${familyId}`, { headers });
  }

  it.each(["OWNER", "MEMBER"])(
    "returns the family summary to an active %s",
    async (role) => {
      const profileId = role === "OWNER" ? fixture.ownerId : fixture.memberId;
      const response = await getFamily(fixture.familyId, profileId);

      expect(response.status).toBe(200);
      expect(await response.json()).toEqual({
        id: fixture.familyId,
        name: "Test family",
      });
    }
  );

  it("uses the current membership status with the same JWT", async () => {
    const token = await signer.signAsync({ sub: fixture.memberId });
    const headers = { Authorization: `Bearer ${token}` };
    const path = `${url}/v1/families/${fixture.familyId}`;

    const activeResponse = await fetch(path, { headers });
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

    const inactiveResponse = await fetch(path, { headers });
    expect(inactiveResponse.status).toBe(404);
    expect(await inactiveResponse.json()).toEqual(notFound);
  });

  it("returns the same not-found response for an outsider and a missing family", async () => {
    const outsiderResponse = await getFamily(
      fixture.familyId,
      fixture.outsiderId
    );
    const missingFamilyResponse = await getFamily(
      crypto.randomUUID(),
      fixture.memberId
    );

    expect(outsiderResponse.status).toBe(404);
    expect(await outsiderResponse.json()).toEqual(notFound);
    expect(missingFamilyResponse.status).toBe(404);
    expect(await missingFamilyResponse.json()).toEqual(notFound);
  });

  it("requires a valid JWT and validates the family UUID", async () => {
    const unauthenticated = await getFamily(fixture.familyId);
    expect(unauthenticated.status).toBe(401);
    expect(await unauthenticated.json()).toEqual({
      code: "UNAUTHORIZED",
      message: "Unauthorized",
    });

    const invalidToken = await new JwtService({
      secret: "different-test-signing-key",
    }).signAsync({ sub: fixture.memberId });
    const invalidCredentials = await fetch(
      `${url}/v1/families/${fixture.familyId}`,
      { headers: { Authorization: `Bearer ${invalidToken}` } }
    );
    expect(invalidCredentials.status).toBe(401);

    const invalidSubject = await signer.signAsync({ sub: "not-a-profile-id" });
    const malformedCredentials = await fetch(
      `${url}/v1/families/${fixture.familyId}`,
      { headers: { Authorization: `Bearer ${invalidSubject}` } }
    );
    expect(malformedCredentials.status).toBe(401);

    const malformedId = await fetch(`${url}/v1/families/not-a-uuid`, {
      headers: {
        Authorization: `Bearer ${await signer.signAsync({ sub: fixture.memberId })}`,
      },
    });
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
});
