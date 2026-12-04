import type { FamilyLocationsResponseDto } from "../src/modules/location/presentation/dto/family-locations-response.dto.js";
import type { ShareResponseDto } from "../src/modules/location/presentation/dto/share-response.dto.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

describe("Location Shares API with PostgreSQL (W1-T10)", () => {
  let app: TestApp;
  let familyId: string;
  let memberAId: string;
  let memberBId: string;
  let memberCId: string;
  let tokenA: string;
  let tokenB: string;
  let tokenC: string;
  let tokenOutsider: string;

  beforeAll(async () => {
    app = await startTestApp({ env: { RATE_LIMIT_LOGIN_IP: "1000/300" } });
  });

  afterAll(async () => {
    await app?.close();
  });

  // The shared Jest e2e setup resets PostgreSQL before this hook.
  beforeEach(async () => {
    const { prisma, url } = app;
    const [owner, a1, a2, a3, b1] = await Promise.all([
      createUser(prisma, { displayName: "Owner A" }),
      createUser(prisma, { displayName: "A1" }),
      createUser(prisma, { displayName: "A2" }),
      createUser(prisma, { displayName: "A3" }),
      createUser(prisma, { displayName: "B1" }),
    ]);
    const [familyA] = await Promise.all([
      createFamily(prisma, { owner, members: [a1, a2, a3], name: "Family A" }),
      createFamily(prisma, { owner: b1, name: "Family B" }),
    ]);
    familyId = familyA.id;
    memberAId = a1.id;
    memberBId = a2.id;
    memberCId = a3.id;
    tokenA = await loginAs(url, a1);
    tokenB = await loginAs(url, a2);
    tokenC = await loginAs(url, a3);
    tokenOutsider = await loginAs(url, b1);
  });

  function request(
    token: string,
    method: string,
    path: string,
    body?: unknown
  ) {
    return fetch(`${app.url}/v1${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: JSON.stringify(body),
    });
  }

  function shareCommand(recipients?: string[]) {
    return {
      familyId,
      recipients,
      expiry: new Date(Date.now() + 30 * 60_000).toISOString(),
      commandId: crypto.randomUUID(),
    };
  }

  async function startShare(token: string, recipients?: string[]) {
    const command = { ...shareCommand(recipients), ownerUserId: memberCId };
    const res = await request(token, "POST", "/shares", command);
    expect(res.status).toBe(201);
    const share = (await res.json()) as ShareResponseDto;
    expect(share.expiresAt).toBe(command.expiry);
    return share;
  }

  function sample(seq = 1) {
    return {
      sampleId: crypto.randomUUID(),
      seq,
      lat: 0.125,
      lon: -140.25,
      accuracy: 12,
      capturedAt: new Date(Date.now() - 1_000).toISOString(),
    };
  }

  async function publishSample(token: string, shareId: string, fix = sample()) {
    const res = await request(token, "PUT", `/shares/${shareId}/location`, fix);
    expect(res.status).toBe(204);
    return fix;
  }

  function stopShare(token: string, shareId: string) {
    return request(token, "POST", `/shares/${shareId}/stop`);
  }

  function patchShare(token: string, shareId: string, body: unknown) {
    return request(token, "PATCH", `/shares/${shareId}`, body);
  }

  function readLocations(token: string) {
    return request(token, "GET", `/families/${familyId}/locations`);
  }

  async function getFamilyLocations(token: string) {
    const res = await readLocations(token);
    expect(res.status).toBe(200);
    const locations = (await res.json()) as FamilyLocationsResponseDto;
    expect(locations.familyId).toBe(familyId);
    return locations;
  }

  async function a1Location(token: string) {
    const { members } = await getFamilyLocations(token);
    return members.find((member) => member.userId === memberAId);
  }

  async function deactivateA1() {
    await app.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: memberAId } },
      data: { status: "INACTIVE" },
    });
  }

  function storedSamples(shareId: string) {
    return app.prisma.locationSample.findMany({ where: { share_id: shareId } });
  }

  it("T02/T03: shares a fresh sample with A2 only, then stops idempotently", async () => {
    const share = await startShare(tokenA, [memberBId]);
    expect(share).toMatchObject({
      familyId,
      ownerUserId: memberAId,
      recipients: [memberBId],
      visibilityMode: "RECIPIENTS",
    });
    const beforePublish = Date.now();
    const fix = await publishSample(tokenA, share.id);
    const visible = await a1Location(tokenB);
    expect(visible).toMatchObject({
      shareId: share.id,
      lat: fix.lat,
      lon: fix.lon,
      accuracy: fix.accuracy,
      capturedAt: fix.capturedAt,
      freshness: "FRESH",
    });
    const receivedAt = Date.parse(visible?.receivedAt ?? "");
    expect(receivedAt).toBeGreaterThanOrEqual(beforePublish);
    expect(receivedAt).toBeLessThanOrEqual(Date.now());
    expect(await a1Location(tokenC)).toBeUndefined();

    expect((await stopShare(tokenA, share.id)).status).toBe(204);
    expect(await a1Location(tokenB)).toMatchObject({
      freshness: "SHARING_OFF",
      lat: null,
      lon: null,
      accuracy: null,
      capturedAt: null,
      receivedAt: null,
    });
    const stopped = await app.prisma.locationShare.findUniqueOrThrow({
      where: { id: share.id },
    });
    expect(stopped.revoked_at).not.toBeNull();
    expect(await a1Location(tokenC)).toBeUndefined();
    expect((await stopShare(tokenA, share.id)).status).toBe(204);
    expect(
      await app.prisma.locationShare.findUnique({
        where: { id: share.id },
      })
    ).toEqual(stopped);

    const next = await startShare(tokenA, [memberBId]);
    const { members } = await getFamilyLocations(tokenB);
    expect(members.filter(({ userId }) => userId === memberAId)).toEqual([
      expect.objectContaining({ shareId: next.id, freshness: "UNKNOWN" }),
    ]);
  });

  it("returns one latest visible ended share per owner without sample fields", async () => {
    const older = await startShare(tokenA, [memberBId]);
    await app.prisma.locationShare.update({
      where: { id: older.id },
      data: { started_at: new Date(Date.now() - 60_000) },
    });
    await publishSample(tokenA, older.id);
    expect((await stopShare(tokenA, older.id)).status).toBe(204);

    const latestVisible = await startShare(tokenA, [memberBId]);
    await publishSample(tokenA, latestVisible.id);
    expect((await stopShare(tokenA, latestVisible.id)).status).toBe(204);

    const hidden = await startShare(tokenA, [memberCId]);
    await publishSample(tokenA, hidden.id);

    const { members } = await getFamilyLocations(tokenB);
    expect(members.filter(({ userId }) => userId === memberAId)).toEqual([
      expect.objectContaining({
        shareId: latestVisible.id,
        freshness: "SHARING_OFF",
        lat: null,
        receivedAt: null,
      }),
    ]);
    expect(await a1Location(tokenC)).toMatchObject({
      shareId: hidden.id,
      freshness: "FRESH",
    });
  });

  it("T03: immediately hides A1 from A3 after PATCH removes A3", async () => {
    const share = await startShare(tokenA, [memberBId, memberCId]);
    const fix = await publishSample(tokenA, share.id);
    expect(await a1Location(tokenC)).toMatchObject({ lat: fix.lat });

    const response = await patchShare(tokenA, share.id, {
      visibilityMode: "RECIPIENTS",
      recipients: [memberBId],
    });
    expect(response.status).toBe(200);
    expect(await response.json()).toMatchObject({ recipients: [memberBId] });
    expect(await a1Location(tokenC)).toBeUndefined();
    expect(await a1Location(tokenB)).toMatchObject({ lat: fix.lat });
  });

  it.each(["GET", "POST", "PUT", "stop", "PATCH"] as const)(
    "T12: returns 404 for an outsider on Location %s",
    async (operation) => {
      const share = await startShare(tokenA);
      const fix = await publishSample(tokenA, share.id);
      const actions = {
        GET: () => readLocations(tokenOutsider),
        POST: () => request(tokenOutsider, "POST", "/shares", shareCommand()),
        PUT: () =>
          request(
            tokenOutsider,
            "PUT",
            `/shares/${share.id}/location`,
            sample(2)
          ),
        stop: () => stopShare(tokenOutsider, share.id),
        PATCH: () =>
          patchShare(tokenOutsider, share.id, {
            visibilityMode: "RECIPIENTS",
            recipients: [memberCId],
          }),
      };
      await expectOutsider404(await actions[operation]());
      expect(await app.prisma.locationShare.count()).toBe(1);
      expect(await storedSamples(share.id)).toHaveLength(1);
      expect(await a1Location(tokenB)).toMatchObject({
        lat: fix.lat,
        freshness: "FRESH",
      });
    }
  );

  it.each(["publish", "stop"] as const)(
    "returns 404 when A2 tries to %s A1's share",
    async (operation) => {
      const share = await startShare(tokenA, [memberBId]);
      const fix = await publishSample(tokenA, share.id);
      const response =
        operation === "publish"
          ? await request(tokenB, "PUT", `/shares/${share.id}/location`, {
              ...sample(2),
              lat: 0.5,
            })
          : await stopShare(tokenB, share.id);
      await expectOutsider404(response);
      expect(await storedSamples(share.id)).toHaveLength(1);
      expect(await a1Location(tokenB)).toMatchObject({
        lat: fix.lat,
        freshness: "FRESH",
      });
    }
  );

  it("returns 404 when a revoked A1 reads using the old JWT", async () => {
    const share = await startShare(tokenB);
    const fix = await publishSample(tokenB, share.id);
    expect((await getFamilyLocations(tokenA)).members).toContainEqual(
      expect.objectContaining({ userId: memberBId, lat: fix.lat })
    );
    await deactivateA1();
    await expectOutsider404(await readLocations(tokenA));
  });

  it("returns 404 without writing when a revoked A1 publishes using the old share and JWT", async () => {
    const share = await startShare(tokenA);
    await publishSample(tokenA, share.id);
    const before = await storedSamples(share.id);
    await deactivateA1();
    const response = await request(
      tokenA,
      "PUT",
      `/shares/${share.id}/location`,
      sample(2)
    );
    await expectOutsider404(response);
    expect(await storedSamples(share.id)).toEqual(before);
  });

  it("deduplicates sampleId in PostgreSQL even when the retry has a higher seq", async () => {
    const share = await startShare(tokenA);
    const fix = await publishSample(tokenA, share.id);
    await publishSample(tokenA, share.id, fix);
    await publishSample(tokenA, share.id, { ...fix, seq: 2, lat: 0.5 });

    const samples = await storedSamples(share.id);
    expect(samples).toHaveLength(1);
    expect(samples[0]).toMatchObject({
      client_sample_id: fix.sampleId,
      seq: 1,
      lat: fix.lat,
    });
    expect(await a1Location(tokenB)).toMatchObject({ lat: fix.lat });
  });

  it("ignores seq 8 after seq 10 even when seq 8 has newer capturedAt", async () => {
    const share = await startShare(tokenA);
    const fix = await publishSample(tokenA, share.id, {
      ...sample(10),
      capturedAt: new Date(Date.now() - 30_000).toISOString(),
    });
    await publishSample(tokenA, share.id, { ...sample(8), lat: 0.5 });

    expect(await storedSamples(share.id)).toHaveLength(1);
    expect(await a1Location(tokenB)).toMatchObject({
      lat: fix.lat,
      capturedAt: fix.capturedAt,
    });
  });

  it.each(["expired", "stopped"] as const)(
    "rejects new samples for a %s share with 410",
    async (state) => {
      const share = await startShare(tokenA);
      await publishSample(tokenA, share.id);
      const before = await storedSamples(share.id);
      if (state === "expired") {
        await app.prisma.locationShare.update({
          where: { id: share.id },
          data: { expires_at: new Date(Date.now() - 1_000) },
        });
      } else {
        expect((await stopShare(tokenA, share.id)).status).toBe(204);
      }
      const res = await request(
        tokenA,
        "PUT",
        `/shares/${share.id}/location`,
        sample(2)
      );
      expect(res.status).toBe(410);
      expect(await storedSamples(share.id)).toEqual(before);
    }
  );
});
