/**
 * `POST /v1/shares` commandId replay (#125): the same body returns the
 * original share, a changed body is a 409, and a caller who left the Family
 * gets the outsider 404. Also `POST /v1/shares/:id/stop` with a malformed id.
 */
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

describe("POST /v1/shares commandId replay (#125)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp({ env: { RATE_LIMIT_LOGIN_IP: "1000/300" } });
  });

  afterAll(async () => {
    await api?.close();
  });

  function post(token: string, path: string, body?: unknown) {
    return fetch(`${api.url}/v1${path}`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  /** A Member of Family A who has started one share. */
  async function memberWithShare() {
    const owner = await createUser(api.prisma, { displayName: "Owner A" });
    const member = await createUser(api.prisma, { displayName: "A1" });
    const family = await createFamily(api.prisma, {
      owner,
      members: [member],
    });
    const token = await loginAs(api.url, member);
    const command = {
      familyId: family.id,
      expiry: new Date(Date.now() + 30 * 60_000).toISOString(),
      commandId: crypto.randomUUID(),
    };
    const first = await post(token, "/shares", command);
    expect(first.status).toBe(201);
    const share = (await first.json()) as { id: string };
    return { owner, member, family, token, command, share };
  }

  function sharesOf(userId: string) {
    return api.prisma.locationShare.findMany({
      where: { owner_user_id: userId },
      select: { id: true, family_id: true, expires_at: true },
    });
  }

  it("returns the original share for the same commandId and body", async () => {
    const { member, token, command, share } = await memberWithShare();

    const retry = await post(token, "/shares", command);
    const upperCaseRetry = await post(token, "/shares", {
      ...command,
      familyId: command.familyId.toUpperCase(),
    });

    expect([retry.status, upperCaseRetry.status]).toEqual([201, 201]);
    expect(await retry.json()).toMatchObject({ id: share.id });
    expect(await upperCaseRetry.json()).toMatchObject({ id: share.id });
    expect(await sharesOf(member.id)).toHaveLength(1);
  });

  it("answers 409 COMMAND_ID_CONFLICT when the expiry changes", async () => {
    const { member, token, command } = await memberWithShare();
    const before = await sharesOf(member.id);

    const retry = await post(token, "/shares", {
      ...command,
      expiry: new Date(Date.now() + 60 * 60_000).toISOString(),
    });

    expect(retry.status).toBe(409);
    expect(await retry.json()).toEqual({
      code: "COMMAND_ID_CONFLICT",
      message: expect.any(String),
    });
    expect(await sharesOf(member.id)).toEqual(before);
  });

  it("answers 409 COMMAND_ID_CONFLICT when the familyId changes", async () => {
    const { member, token, command } = await memberWithShare();
    const before = await sharesOf(member.id);

    const retry = await post(token, "/shares", {
      ...command,
      familyId: crypto.randomUUID(),
    });

    expect(retry.status).toBe(409);
    expect(await retry.json()).toMatchObject({ code: "COMMAND_ID_CONFLICT" });
    expect(await sharesOf(member.id)).toEqual(before);
  });

  it("gives the outsider 404 to a replay after the caller left the Family", async () => {
    const { member, family, token, command } = await memberWithShare();
    await api.prisma.familyMember.update({
      where: {
        family_id_user_id: { family_id: family.id, user_id: member.id },
      },
      data: { status: "INACTIVE" },
    });

    await expectOutsider404(await post(token, "/shares", command));
  });

  it("answers 400 to stop with a malformed share id", async () => {
    const { token } = await memberWithShare();

    const response = await post(token, "/shares/not-a-uuid/stop");

    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({ code: "VALIDATION_FAILED" });
  });
});
