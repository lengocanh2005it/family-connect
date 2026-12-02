import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

describe("E2E harness", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    await api?.close();
  });

  describe("database reset between tests", () => {
    // These two tests run in order: the first leaves rows behind and the
    // second proves the shared reset removed them.
    it("leaves rows behind on purpose", async () => {
      const owner = await createUser(api.prisma);
      await createFamily(api.prisma, { owner });
      expect(await api.prisma.profile.count()).toBe(1);
    });

    it("starts the next test with an empty database", async () => {
      expect(await api.prisma.profile.count()).toBe(0);
      expect(await api.prisma.family.count()).toBe(0);
      expect(await api.prisma.familyMember.count()).toBe(0);
    });
  });

  it("creates a Family with an active Owner and active Members", async () => {
    const owner = await createUser(api.prisma, { displayName: "Owner" });
    const member = await createUser(api.prisma, { displayName: "Member" });
    const family = await createFamily(api.prisma, {
      owner,
      members: [member],
      name: "Harness family",
    });

    expect(family).toEqual({ id: expect.any(String), name: "Harness family" });
    expect(
      await api.prisma.familyMember.findMany({
        where: { family_id: family.id },
        select: { user_id: true, role: true, status: true },
        orderBy: { role: "asc" },
      })
    ).toEqual([
      { user_id: owner.id, role: "OWNER", status: "ACTIVE" },
      { user_id: member.id, role: "MEMBER", status: "ACTIVE" },
    ]);
  });

  it("logs in through the real Auth API", async () => {
    const user = await createUser(api.prisma, { displayName: "Logged in" });
    const token = await loginAs(api.url, user);

    const response = await fetch(`${api.url}/v1/me`, {
      headers: { ...clientHeaders, Authorization: `Bearer ${token}` },
    });
    expect(response.status).toBe(200);
    expect(await response.json()).toMatchObject({
      id: user.id,
      email: user.email,
      displayName: "Logged in",
    });
  });

  it("refuses an outsider from another Family with 404 (W1-B2)", async () => {
    const familyA = await createFamily(api.prisma, {
      owner: await createUser(api.prisma),
    });
    const outsider = await createUser(api.prisma);
    await createFamily(api.prisma, { owner: outsider });
    const token = await loginAs(api.url, outsider);

    const response = await fetch(`${api.url}/v1/families/${familyA.id}`, {
      headers: { ...clientHeaders, Authorization: `Bearer ${token}` },
    });
    await expectOutsider404(response);
  });

  it("fails expectOutsider404 when the response leaks the resource", async () => {
    const leak = new Response(JSON.stringify({ id: "x" }), { status: 200 });
    await expect(expectOutsider404(leak)).rejects.toThrow();
    const wrongBody = new Response(
      JSON.stringify({ code: "FORBIDDEN", message: "Family Owner required" }),
      { status: 404 }
    );
    await expect(expectOutsider404(wrongBody)).rejects.toThrow();
  });
});
