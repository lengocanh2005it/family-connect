/**
 * Saved places (F08, W3-T1) against PostgreSQL: visibility, duplicates,
 * idempotent create, and the outsider / revoked-member 404.
 * Synthetic coordinates only.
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

describe("Saved places API (F08)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    await api?.close();
  });

  async function arrange() {
    const anh = await createUser(api.prisma, { displayName: "Anh" });
    const bao = await createUser(api.prisma, { displayName: "Bao" });
    const outsider = await createUser(api.prisma, { displayName: "Outsider" });
    const family = await createFamily(api.prisma, {
      owner: anh,
      members: [bao],
    });
    await createFamily(api.prisma, { owner: outsider });
    return {
      anh,
      bao,
      familyId: family.id,
      anhToken: await loginAs(api.url, anh),
      baoToken: await loginAs(api.url, bao),
      outsiderToken: await loginAs(api.url, outsider),
    };
  }

  function call(token: string, method: string, path: string, body?: unknown) {
    return fetch(`${api.url}/v1${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  const place = (overrides: object = {}) => ({
    requestId: crypto.randomUUID(),
    name: "Home",
    lat: 10.5,
    lon: 106.5,
    visibility: "SHARED",
    ...overrides,
  });

  it("saves a picked point once per requestId, then lists it", async () => {
    const { familyId, anh, anhToken } = await arrange();
    const body = place({ name: "  Home  " });
    const first = await call(
      anhToken,
      "POST",
      `/families/${familyId}/places`,
      body
    );
    expect(first.status).toBe(201);
    const created = await first.json();
    expect(created).toMatchObject({
      familyId,
      createdBy: anh.id,
      name: "Home",
      lat: 10.5,
      lon: 106.5,
      visibility: "SHARED",
    });

    const retry = await call(
      anhToken,
      "POST",
      `/families/${familyId}/places`,
      body
    );
    expect(retry.status).toBe(200);
    expect((await retry.json()).id).toBe(created.id);
    expect(await api.prisma.savedPlace.count()).toBe(1);
  });

  it("stores one place when the same request races", async () => {
    const { familyId, anhToken } = await arrange();
    const body = place();
    const responses = await Promise.all(
      [1, 2, 3].map(() =>
        call(anhToken, "POST", `/families/${familyId}/places`, body)
      )
    );
    expect(responses.map((r) => r.status).sort()).toEqual([200, 200, 201]);
    expect(await api.prisma.savedPlace.count()).toBe(1);
  });

  it("rejects bad coordinates and a duplicate name", async () => {
    const { familyId, anhToken } = await arrange();
    const path = `/families/${familyId}/places`;
    for (const bad of [
      { lat: 91 },
      { lon: -181 },
      { lat: "10" },
      { name: " " },
    ]) {
      const response = await call(anhToken, "POST", path, place(bad));
      expect(response.status).toBe(400);
    }
    expect((await call(anhToken, "POST", path, place())).status).toBe(201);
    const duplicate = await call(
      anhToken,
      "POST",
      path,
      place({ name: "HOME" })
    );
    expect(duplicate.status).toBe(409);
    expect((await duplicate.json()).code).toBe("PLACE_NAME_TAKEN");
  });

  it("hides a PRIVATE place from other members", async () => {
    const { familyId, anhToken, baoToken } = await arrange();
    const path = `/families/${familyId}/places`;
    const secret = await (
      await call(
        anhToken,
        "POST",
        path,
        place({ name: "Secret", visibility: "PRIVATE" })
      )
    ).json();
    await call(anhToken, "POST", path, place({ name: "School" }));

    const seenByBao = await (await call(baoToken, "GET", path)).json();
    expect(seenByBao.map((p: { name: string }) => p.name)).toEqual(["School"]);
    const seenByAnh = await (await call(anhToken, "GET", path)).json();
    expect(seenByAnh).toHaveLength(2);

    await expectOutsider404(
      await call(baoToken, "PATCH", `${path}/${secret.id}`, { name: "Mine" })
    );
    await expectOutsider404(
      await call(baoToken, "DELETE", `${path}/${secret.id}`)
    );
  });

  it("lets only the creator change or delete a SHARED place", async () => {
    const { familyId, anhToken, baoToken } = await arrange();
    const path = `/families/${familyId}/places`;
    const { id } = await (await call(anhToken, "POST", path, place())).json();

    const byBao = await call(baoToken, "PATCH", `${path}/${id}`, {
      name: "Mine",
    });
    expect(byBao.status).toBe(403);
    expect((await call(baoToken, "DELETE", `${path}/${id}`)).status).toBe(403);

    const renamed = await call(anhToken, "PATCH", `${path}/${id}`, {
      name: "Grandma",
      lat: null,
      visibility: "PRIVATE",
    });
    expect(renamed.status).toBe(200);
    expect(await renamed.json()).toMatchObject({
      name: "Grandma",
      lat: 10.5,
      visibility: "PRIVATE",
    });
    expect((await call(anhToken, "DELETE", `${path}/${id}`)).status).toBe(204);
    expect(await api.prisma.savedPlace.count()).toBe(0);
  });

  it("answers an outsider and a revoked member with the outsider 404", async () => {
    const { familyId, anh, anhToken, outsiderToken } = await arrange();
    const path = `/families/${familyId}/places`;
    const { id } = await (await call(anhToken, "POST", path, place())).json();

    await expectOutsider404(await call(outsiderToken, "GET", path));
    await expectOutsider404(
      await call(outsiderToken, "DELETE", `${path}/${id}`)
    );

    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: anh.id } },
      data: { status: "INACTIVE" },
    });
    await expectOutsider404(await call(anhToken, "GET", path));
    await expectOutsider404(await call(anhToken, "POST", path, place()));
    await expectOutsider404(
      await call(anhToken, "PATCH", `${path}/${id}`, { name: "Still mine?" })
    );
    await expectOutsider404(await call(anhToken, "DELETE", `${path}/${id}`));
  });
});
