import { createApiDocument } from "../src/configure-swagger.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

/** POST /v1/invites/preview (W3-N5, #304): read-only invite peek for a signed-in Profile. */
describe("Family Invite preview (#304)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp({
      env: {
        RATE_LIMIT_LOGIN_IP: "1000/60",
        RATE_LIMIT_INVITE_PREVIEW_IP: "1000/60",
        RATE_LIMIT_INVITE_PREVIEW_PROFILE: "1000/60",
      },
    });
  });

  afterAll(() => api?.close());

  async function setup() {
    const inviter = await createUser(api.prisma, {
      displayName: "Ivy Inviter",
    });
    const family = await createFamily(api.prisma, {
      owner: inviter,
      name: "Preview family",
    });
    // A signed-in outsider: owner of another Family, never a member of this one.
    const outsider = await createUser(api.prisma, {
      displayName: "Oscar Outsider",
    });
    await createFamily(api.prisma, { owner: outsider, name: "Other family" });
    const inviterToken = await loginAs(api.url, inviter);
    const outsiderToken = await loginAs(api.url, outsider);
    const created = await fetch(`${api.url}/v1/families/${family.id}/invites`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${inviterToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({}),
    });
    expect(created.status).toBe(201);
    const invite = (await created.json()) as {
      token: string;
      expiresAt: string;
    };
    return { inviter, family, outsider, outsiderToken, invite };
  }

  function preview(token: string | null, body: unknown, version?: string) {
    return fetch(`${api.url}/v1/invites/preview`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        ...(version ? { "X-Client-Version": version } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        "Content-Type": "application/json",
      },
      body: JSON.stringify(body),
    });
  }

  it("returns family, inviter and expiry to a signed-in non-member without consuming the invite", async () => {
    const { family, outsiderToken, invite } = await setup();
    const response = await preview(outsiderToken, { token: invite.token });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({
      familyName: "Preview family",
      inviterName: "Ivy Inviter",
      expiresAt: invite.expiresAt,
    });
    // Read-only: still unused, and a fresh guest can still claim it afterwards.
    expect(
      await api.prisma.familyInvite.findFirstOrThrow({
        where: { family_id: family.id },
        select: { used_at: true, claimed_by: true },
      })
    ).toEqual({ used_at: null, claimed_by: null });
    const guest = await createUser(api.prisma, { displayName: "Gina Guest" });
    const claim = await fetch(`${api.url}/v1/invites/claim`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await loginAs(api.url, guest)}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ token: invite.token }),
    });
    expect(claim.status).toBe(201);
  });

  it("requires a JWT (401) and the minimum app version (426)", async () => {
    const { outsiderToken, invite } = await setup();
    const anonymous = await preview(null, { token: invite.token });
    expect(anonymous.status).toBe(401);
    expect(await anonymous.json()).toEqual({
      code: "UNAUTHORIZED",
      message: "Unauthorized",
    });
    expect(
      (await preview(outsiderToken, { token: invite.token }, "1.0.0")).status
    ).toBe(426);
  });

  it("answers 404 for an unknown token", async () => {
    const { outsiderToken } = await setup();
    const response = await preview(outsiderToken, {
      token: "0000000000000000",
    });
    expect(response.status).toBe(404);
    expect(await response.json()).toEqual({
      code: "NOT_FOUND",
      message: "Not found",
    });
  });

  it("answers 410 INVITE_UNAVAILABLE for expired, revoked and inviter-deleted invites", async () => {
    const { family, outsiderToken, invite } = await setup();
    const unavailable = { code: "INVITE_UNAVAILABLE" };

    await api.prisma.familyInvite.updateMany({
      where: { family_id: family.id },
      data: { expires_at: new Date(Date.now() - 60_000) },
    });
    let response = await preview(outsiderToken, { token: invite.token });
    expect(response.status).toBe(410);
    expect(await response.json()).toMatchObject(unavailable);

    await api.prisma.familyInvite.updateMany({
      where: { family_id: family.id },
      data: {
        expires_at: new Date(Date.now() + 3_600_000),
        revoked_at: new Date(),
      },
    });
    response = await preview(outsiderToken, { token: invite.token });
    expect(response.status).toBe(410);
    expect(await response.json()).toMatchObject(unavailable);

    // created_by cleared (SetNull) is the state left when the inviter Profile is deleted.
    await api.prisma.familyInvite.updateMany({
      where: { family_id: family.id },
      data: { revoked_at: null, created_by: null },
    });
    response = await preview(outsiderToken, { token: invite.token });
    expect(response.status).toBe(410);
    expect(await response.json()).toMatchObject(unavailable);
  });

  it("answers 409 INVITE_ALREADY_USED once the invite is claimed, even to the claimant", async () => {
    const { outsiderToken, invite } = await setup();
    const guest = await createUser(api.prisma, { displayName: "Gina Guest" });
    const guestToken = await loginAs(api.url, guest);
    const claim = await fetch(`${api.url}/v1/invites/claim`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${guestToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ token: invite.token }),
    });
    expect(claim.status).toBe(201);

    for (const token of [outsiderToken, guestToken]) {
      const response = await preview(token, { token: invite.token });
      expect(response.status).toBe(409);
      expect(await response.json()).toMatchObject({
        code: "INVITE_ALREADY_USED",
      });
    }
  });

  it("answers 400 for a missing or malformed token and for unparsable bodies", async () => {
    const { outsiderToken } = await setup();
    for (const body of [{}, { token: 123 }, { token: "not a token!" }]) {
      const response = await preview(outsiderToken, body);
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        code: "VALIDATION_FAILED",
        message: "Validation failed",
      });
    }
    const unparsable = await fetch(`${api.url}/v1/invites/preview`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${outsiderToken}`,
        "Content-Type": "application/octet-stream",
      },
      body: "not JSON",
    });
    expect(unparsable.status).toBe(400);
    expect(await unparsable.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Validation failed",
    });
  });

  it("publishes the preview contract in Swagger", () => {
    const route = createApiDocument(api.app).paths["/v1/invites/preview"]?.post;
    expect(route?.security).toEqual([{ bearer: [] }]);
    expect(Object.keys(route?.responses ?? {})).toEqual([
      "200",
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
        "RATE_LIMIT_INVITE_PREVIEW_PROFILE=10/900"
      ),
    });
    expect(route?.responses["200"]).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/FamilyInvitePreviewDto"
    );
    expect(route?.requestBody).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/ClaimFamilyInviteDto"
    );
  });
});
