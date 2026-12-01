/**
 * Manual check-in / check-out (F09, W3-T2, W3-T6) against PostgreSQL:
 * T07 labels, requestId idempotency, double check-in, hidden private places,
 * the CHECKIN_CREATED notification, and the outsider / revoked-member 404.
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

describe("Check-ins API (F09)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    await api?.close();
  });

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

  async function arrange() {
    const anh = await createUser(api.prisma, { displayName: "Anh" });
    const bao = await createUser(api.prisma, { displayName: "Bao" });
    const outsider = await createUser(api.prisma, { displayName: "Outsider" });
    const { id: familyId } = await createFamily(api.prisma, {
      owner: anh,
      members: [bao],
    });
    await createFamily(api.prisma, { owner: outsider });
    const anhToken = await loginAs(api.url, anh);
    const save = async (name: string, visibility: string) =>
      (
        await (
          await call(anhToken, "POST", `/families/${familyId}/places`, {
            requestId: crypto.randomUUID(),
            name,
            lat: 10.5,
            lon: 106.5,
            visibility,
          })
        ).json()
      ).id as string;
    return {
      anh,
      bao,
      familyId,
      path: `/families/${familyId}/checkins`,
      home: await save("Home", "SHARED"),
      secret: await save("Secret", "PRIVATE"),
      anhToken,
      baoToken: await loginAs(api.url, bao),
      outsiderToken: await loginAs(api.url, outsider),
    };
  }

  const checkin = (placeId: string, overrides: object = {}) => ({
    requestId: crypto.randomUUID(),
    placeId,
    type: "IN",
    ...overrides,
  });

  it("records MANUAL and UNVERIFIED, ignoring a forged verification (T07)", async () => {
    const { path, home, anh, anhToken } = await arrange();
    const response = await call(
      anhToken,
      "POST",
      path,
      checkin(home, { verification: "VERIFIED", source: "GEOFENCE" })
    );
    expect(response.status).toBe(201);
    expect(await response.json()).toMatchObject({
      userId: anh.id,
      placeId: home,
      placeName: "Home",
      type: "IN",
      source: "MANUAL",
      verification: "UNVERIFIED",
    });
  });

  it("is VERIFIED when the server accepts the submitted fix", async () => {
    const { path, home, anhToken } = await arrange();
    const fix = {
      lat: 10.5004,
      lon: 106.5,
      accuracy: 15,
      capturedAt: new Date().toISOString(),
    };
    const response = await call(anhToken, "POST", path, checkin(home, { fix }));
    expect((await response.json()).verification).toBe("VERIFIED");
    const bad = await call(anhToken, "POST", path, {
      ...checkin(home, { type: "OUT" }),
      fix: { ...fix, lat: 91 },
    });
    expect(bad.status).toBe(400);
  });

  it("stores one check-in and one notification for a retried requestId", async () => {
    const { path, home, bao, anhToken } = await arrange();
    const body = checkin(home);
    const responses = await Promise.all(
      [1, 2, 3].map(() => call(anhToken, "POST", path, body))
    );
    expect(responses.map((r) => r.status).sort()).toEqual([200, 200, 201]);
    const ids = new Set(
      await Promise.all(responses.map(async (r) => (await r.json()).id))
    );
    expect(ids.size).toBe(1);
    expect(await api.prisma.checkin.count()).toBe(1);

    const rows = await api.prisma.notification.findMany();
    expect(rows).toEqual([
      expect.objectContaining({
        recipient_id: bao.id,
        event_type: "CHECKIN_CREATED",
        entity_type: "CHECKIN",
        entity_id: [...ids][0],
      }),
    ]);
  });

  it("refuses a double check-in and a check-out without a check-in", async () => {
    const { path, home, anhToken } = await arrange();
    const out = checkin(home, { type: "OUT" });
    const early = await call(anhToken, "POST", path, out);
    expect(early.status).toBe(409);
    expect((await early.json()).code).toBe("NOT_CHECKED_IN");

    expect((await call(anhToken, "POST", path, checkin(home))).status).toBe(
      201
    );
    const twice = await call(anhToken, "POST", path, checkin(home));
    expect(twice.status).toBe(409);
    expect((await twice.json()).code).toBe("ALREADY_CHECKED_IN");
    expect((await call(anhToken, "POST", path, out)).status).toBe(201);
  });

  it("keeps one open check-in when double taps race", async () => {
    const { path, home, anhToken } = await arrange();
    const responses = await Promise.all(
      [1, 2, 3, 4, 5].map(() => call(anhToken, "POST", path, checkin(home)))
    );
    expect(responses.map((r) => r.status).sort()).toEqual([
      201, 409, 409, 409, 409,
    ]);
    expect(await api.prisma.checkin.count()).toBe(1);
  });

  it("hides a PRIVATE place from other members and notifies nobody", async () => {
    const { path, secret, anhToken, baoToken } = await arrange();
    await expectOutsider404(
      await call(baoToken, "POST", path, checkin(secret))
    );
    const own = await call(anhToken, "POST", path, checkin(secret));
    expect(own.status).toBe(201);
    expect(await api.prisma.checkin.count()).toBe(1);
    expect(await api.prisma.notification.count()).toBe(0);
  });

  it("hides check-ins at another member's PRIVATE place from the timeline", async () => {
    const { path, home, secret, anhToken, baoToken } = await arrange();
    await call(anhToken, "POST", path, checkin(secret));
    await call(baoToken, "POST", path, checkin(home));
    const seenByBao = await (await call(baoToken, "GET", path)).json();
    expect(
      seenByBao.items.map((c: { placeName: string }) => c.placeName)
    ).toEqual(["Home"]);
    expect(seenByBao.nextCursor).toBeNull();
    const seenByAnh = await (await call(anhToken, "GET", path)).json();
    expect(seenByAnh.items).toHaveLength(2);
    // Only bao's shared check-in notified anyone (anh).
    expect(await api.prisma.notification.count()).toBe(1);
  });

  it("pages the timeline with an opaque cursor", async () => {
    const { path, home, anhToken, baoToken } = await arrange();
    await call(anhToken, "POST", path, checkin(home));
    await call(baoToken, "POST", path, checkin(home));
    const first = await (await call(anhToken, "GET", `${path}?limit=1`)).json();
    expect(first.items).toHaveLength(1);
    const cursor = encodeURIComponent(first.nextCursor);
    const second = await (
      await call(anhToken, "GET", `${path}?limit=1&cursor=${cursor}`)
    ).json();
    expect(second.items[0].id).not.toBe(first.items[0].id);
    const forged = await call(anhToken, "GET", `${path}?cursor=forged`);
    expect(forged.status).toBe(400);
  });

  it("removes check-ins and their notifications with the place", async () => {
    const { familyId, path, home, anhToken, baoToken } = await arrange();
    await call(baoToken, "POST", path, checkin(home));
    expect(await api.prisma.notification.count()).toBe(1);
    const deleted = await call(
      anhToken,
      "DELETE",
      `/families/${familyId}/places/${home}`
    );
    expect(deleted.status).toBe(204);
    expect(await api.prisma.checkin.count()).toBe(0);
    // entityDeleted soft-deletes (#149), so sync can send a tombstone.
    expect(
      await api.prisma.notification.count({ where: { deleted_at: null } })
    ).toBe(0);
  });

  it("removes other members' check-in notifications when the place turns PRIVATE", async () => {
    const { anh, bao, familyId, path, home, anhToken, baoToken } =
      await arrange();
    // anh's check-in notifies bao; bao's check-in notifies anh, the creator.
    await call(anhToken, "POST", path, checkin(home));
    await call(baoToken, "POST", path, checkin(home));
    const live = (recipientId: string) =>
      api.prisma.notification.count({
        where: { recipient_id: recipientId, deleted_at: null },
      });
    expect([await live(anh.id), await live(bao.id)]).toEqual([1, 1]);

    const updated = await call(
      anhToken,
      "PATCH",
      `/families/${familyId}/places/${home}`,
      { visibility: "PRIVATE" }
    );
    expect(updated.status).toBe(200);
    // bao can no longer see the place, so the inbox must not point at it.
    // The creator still sees every check-in there and keeps hers.
    expect([await live(anh.id), await live(bao.id)]).toEqual([1, 0]);
  });

  it("answers an outsider and a revoked member with the outsider 404", async () => {
    const { familyId, path, home, anh, anhToken, outsiderToken } =
      await arrange();
    await expectOutsider404(await call(outsiderToken, "GET", path));
    await expectOutsider404(
      await call(outsiderToken, "POST", path, checkin(home))
    );

    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: anh.id } },
      data: { status: "INACTIVE" },
    });
    await expectOutsider404(await call(anhToken, "GET", path));
    await expectOutsider404(await call(anhToken, "POST", path, checkin(home)));
    expect(await api.prisma.checkin.count()).toBe(0);
  });
});
