/**
 * Section 12.2 lines that had no direct test on main (W3-B8). The rows that
 * cite these tests are in docs/testing/security-checklist.md.
 */
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  type TestApp,
  type TestUser,
} from "./support/index.js";

describe("Security checklist (Section 12.2)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp({ env: { RATE_LIMIT_LOGIN_IP: "1000/60" } });
  });

  afterAll(() => api?.close());

  function post(token: string, path: string, body: unknown) {
    return fetch(`${api.url}/v1${path}`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(body),
    });
  }

  async function inviteTo(familyId: string, owner: TestUser) {
    const response = await post(
      await loginAs(api.url, owner),
      `/families/${familyId}/invites`,
      {}
    );
    expect(response.status).toBe(201);
    return ((await response.json()) as { token: string }).token;
  }

  async function claim(user: TestUser, token: string) {
    return post(await loginAs(api.url, user), "/invites/claim", { token });
  }

  function expireInvites(familyId: string) {
    return api.prisma.familyInvite.updateMany({
      where: { family_id: familyId },
      data: { expires_at: new Date(Date.now() - 60_000) },
    });
  }

  function memberships(familyId: string) {
    return api.prisma.familyMember.findMany({
      where: { family_id: familyId },
      select: { user_id: true, role: true, status: true },
      orderBy: [{ joined_at: "asc" }, { user_id: "asc" }],
    });
  }

  function invite(familyId: string) {
    return api.prisma.familyInvite.findFirstOrThrow({
      where: { family_id: familyId },
      select: { used_at: true, claimed_by: true },
    });
  }

  describe("used and expired Family Invites", () => {
    it("answers 409 INVITE_ALREADY_USED to a different Profile and leaves memberships unchanged", async () => {
      const owner = await createUser(api.prisma);
      const family = await createFamily(api.prisma, { owner });
      const [first, second] = [
        await createUser(api.prisma),
        await createUser(api.prisma),
      ];
      const token = await inviteTo(family.id, owner);
      expect((await claim(first, token)).status).toBe(201);
      const before = await memberships(family.id);

      const response = await claim(second, token);
      expect(response.status).toBe(409);
      expect(await response.json()).toMatchObject({
        code: "INVITE_ALREADY_USED",
      });
      expect(await memberships(family.id)).toEqual(before);
      expect(
        await api.prisma.familyMember.count({ where: { user_id: second.id } })
      ).toBe(0);
    });

    it("answers 410 INVITE_UNAVAILABLE for an expired unused invite and leaves it unused", async () => {
      const owner = await createUser(api.prisma);
      const family = await createFamily(api.prisma, { owner });
      const guest = await createUser(api.prisma);
      const token = await inviteTo(family.id, owner);
      await expireInvites(family.id);
      const before = await memberships(family.id);

      const response = await claim(guest, token);
      expect(response.status).toBe(410);
      expect(await response.json()).toMatchObject({
        code: "INVITE_UNAVAILABLE",
      });
      expect(await memberships(family.id)).toEqual(before);
      expect(await invite(family.id)).toEqual({
        used_at: null,
        claimed_by: null,
      });
    });
  });

  it("the original claimant's retry after expiry returns 200 with one membership", async () => {
    const owner = await createUser(api.prisma);
    const family = await createFamily(api.prisma, { owner });
    const guest = await createUser(api.prisma);
    const token = await inviteTo(family.id, owner);
    const first = await claim(guest, token);
    expect(first.status).toBe(201);
    await expireInvites(family.id);

    const retry = await claim(guest, token);
    expect(retry.status).toBe(200);
    expect(await retry.json()).toEqual(await first.json());
    expect(
      (await memberships(family.id)).filter(
        ({ user_id }) => user_id === guest.id
      )
    ).toEqual([{ user_id: guest.id, role: "MEMBER", status: "ACTIVE" }]);
  });

  it("an inactive row is reactivated as MEMBER only once no other Family membership is active", async () => {
    const ownerA = await createUser(api.prisma);
    const ownerB = await createUser(api.prisma);
    const mover = await createUser(api.prisma);
    const familyA = await createFamily(api.prisma, {
      owner: ownerA,
      members: [mover],
    });
    await api.prisma.familyMember.update({
      where: {
        family_id_user_id: { family_id: familyA.id, user_id: mover.id },
      },
      data: { status: "INACTIVE" },
    });
    await createFamily(api.prisma, { owner: ownerB, members: [mover] });
    const token = await inviteTo(familyA.id, ownerA);

    const response = await claim(mover, token);
    expect(response.status).toBe(409);
    expect(await response.json()).toMatchObject({ code: "ALREADY_IN_FAMILY" });
    expect(
      (await memberships(familyA.id)).find(
        ({ user_id }) => user_id === mover.id
      )
    ).toEqual({ user_id: mover.id, role: "MEMBER", status: "INACTIVE" });
    expect(await invite(familyA.id)).toEqual({
      used_at: null,
      claimed_by: null,
    });

    // Once the other membership ends, the same invite reactivates the row.
    await api.prisma.familyMember.updateMany({
      where: { user_id: mover.id, status: "ACTIVE" },
      data: { status: "INACTIVE" },
    });
    expect((await claim(mover, token)).status).toBe(201);
    expect(
      (await memberships(familyA.id)).find(
        ({ user_id }) => user_id === mover.id
      )
    ).toEqual({ user_id: mover.id, role: "MEMBER", status: "ACTIVE" });
    expect(await invite(familyA.id)).toEqual({
      used_at: expect.any(Date),
      claimed_by: mover.id,
    });
  });

  it("two different request IDs from one Profile create one Family and one 409 ALREADY_IN_FAMILY", async () => {
    const founder = await createUser(api.prisma);
    const token = await loginAs(api.url, founder);
    const responses = await Promise.all(
      ["Family One", "Family Two"].map((name) =>
        post(token, "/families", { requestId: crypto.randomUUID(), name })
      )
    );

    expect(responses.map(({ status }) => status).sort()).toEqual([201, 409]);
    const conflict = responses.find(({ status }) => status === 409)!;
    expect(await conflict.json()).toMatchObject({ code: "ALREADY_IN_FAMILY" });
    expect(
      await api.prisma.familyMember.findMany({
        where: { user_id: founder.id },
        select: { role: true, status: true },
      })
    ).toEqual([{ role: "OWNER", status: "ACTIVE" }]);
    expect(await api.prisma.family.count()).toBe(1);
  });
});
