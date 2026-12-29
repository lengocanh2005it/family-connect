import { Clock } from "../src/shared/clock.js";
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
  type TestUser,
} from "./support/index.js";

describe("Location Shares API with PostgreSQL (W1-T10)", () => {
  let app: TestApp;
  let familyId: string;
  let memberAId: string;
  let memberBId: string;
  let memberCId: string;
  let memberA: TestUser;
  let serverNow: Date | undefined;
  let tokenA: string;
  let tokenB: string;
  let tokenC: string;
  let tokenOutsider: string;
  let tokenOwner: string;

  beforeAll(async () => {
    app = await startTestApp({
      env: { RATE_LIMIT_LOGIN_IP: "1000/300" },
      override: (builder) =>
        builder.overrideProvider(Clock).useValue({
          now: () => serverNow ?? new Date(),
        }),
    });
  });

  afterAll(async () => {
    await app?.close();
  });

  // The shared Jest e2e setup resets PostgreSQL before this hook.
  beforeEach(async () => {
    serverNow = undefined;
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
    memberA = a1;
    memberAId = a1.id;
    memberBId = a2.id;
    memberCId = a3.id;
    tokenA = await loginAs(url, a1);
    tokenB = await loginAs(url, a2);
    tokenC = await loginAs(url, a3);
    tokenOutsider = await loginAs(url, b1);
    tokenOwner = await loginAs(url, owner);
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

  function shareCommand(recipients?: string[], ttlMs = 30 * 60_000) {
    return {
      familyId,
      recipients,
      expiry: new Date(
        (serverNow?.getTime() ?? Date.now()) + ttlMs
      ).toISOString(),
      commandId: crypto.randomUUID(),
    };
  }

  async function startShare(
    token: string,
    recipients?: string[],
    ttlMs?: number
  ) {
    const command = {
      ...shareCommand(recipients, ttlMs),
      ownerUserId: memberCId,
    };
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
      capturedAt: new Date(
        (serverNow?.getTime() ?? Date.now()) - 1_000
      ).toISOString(),
    };
  }

  async function publishSample(
    token: string,
    shareId: string,
    fix: ReturnType<typeof sample> & { batteryPct?: number } = sample()
  ) {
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

  it("rejects an empty recipient list instead of sharing with the whole family", async () => {
    const response = await request(tokenA, "POST", "/shares", shareCommand([]));

    expect(response.status).toBe(400);
  });

  it("F24: a second login can retry the same sample without replacing it", async () => {
    const share = await startShare(tokenA, [memberBId]);
    const fix = await publishSample(tokenA, share.id, {
      ...sample(),
      accuracy: 12.5,
      batteryPct: 72,
    });
    const secondToken = await loginAs(app.url, memberA);
    expect(secondToken).not.toBe(tokenA);
    await publishSample(secondToken, share.id, fix);
    expect(await storedSamples(share.id)).toHaveLength(1);
    expect(await a1Location(tokenB)).toMatchObject({
      shareId: share.id,
      lat: fix.lat,
      lon: fix.lon,
      batteryPct: 72,
    });
  });

  it.each(["STOPPED", "EXPIRED", "REVOKED"] as const)(
    "F24: a restarted sender cannot publish to a %s share after a second login",
    async (state) => {
      serverNow = new Date();
      // Cross the share deadline while both access tokens are still valid.
      const share = await startShare(tokenA, [memberBId], 1_000);
      const accepted = await publishSample(tokenA, share.id);
      const pending = { ...sample(2), batteryPct: 71 };
      const secondToken = await loginAs(app.url, memberA);
      expect(secondToken).not.toBe(tokenA);
      const before = await storedSamples(share.id);

      if (state === "STOPPED") {
        expect((await stopShare(secondToken, share.id)).status).toBe(204);
      } else if (state === "EXPIRED") {
        serverNow = new Date(Date.parse(share.expiresAt) + 1);
      } else {
        await deactivateA1();
      }

      for (const token of [tokenA, secondToken]) {
        for (const fix of [accepted, pending, sample(3)]) {
          const response = await request(
            token,
            "PUT",
            `/shares/${share.id}/location`,
            fix
          );
          if (state === "REVOKED") {
            await expectOutsider404(response);
          } else {
            expect(response.status).toBe(410);
            expect(await response.json()).toMatchObject({ code: "GONE" });
          }
        }
      }
      expect(await storedSamples(share.id)).toEqual(before);
    }
  );

  it.each(["STOPPED", "EXPIRED"] as const)(
    "T11: a new login sees the same %s share even for selected recipients",
    async (status) => {
      serverNow = new Date();
      const share = await startShare(tokenA, [memberBId], 1_000);
      await publishSample(tokenA, share.id);
      expect(await a1Location(tokenA)).toMatchObject({
        shareId: share.id,
        status: "ACTIVE",
      });

      if (status === "STOPPED") {
        expect((await stopShare(tokenA, share.id)).status).toBe(204);
      } else {
        serverNow = new Date(share.expiresAt);
      }

      const newToken = await loginAs(app.url, memberA);
      expect(newToken).not.toBe(tokenA);
      expect(await getFamilyLocations(newToken)).toMatchObject({
        serverTime: serverNow.toISOString(),
        members: [
          {
            shareId: share.id,
            status,
            expiresAt: share.expiresAt,
            freshness: "SHARING_OFF",
            lat: null,
            lon: null,
          },
        ],
      });
      expect((await getFamilyLocations(newToken)).members).toHaveLength(1);
    }
  );

  it("T14: returns ACCURACY_LOW alongside FRESH for a recent fix over 100 m", async () => {
    const share = await startShare(tokenA);
    await publishSample(tokenA, share.id, { ...sample(), accuracy: 101 });
    expect(await a1Location(tokenB)).toMatchObject({
      shareId: share.id,
      accuracy: 101,
      accuracyLow: true,
      freshness: "FRESH",
    });
  });

  it.each([0, 72, 100])(
    "F25: stores battery level %i and returns it to a recipient",
    async (batteryPct) => {
      const share = await startShare(tokenA, [memberBId]);
      await publishSample(tokenA, share.id, { ...sample(), batteryPct });
      expect(await storedSamples(share.id)).toMatchObject([
        { battery_pct: batteryPct },
      ]);
      expect(await a1Location(tokenB)).toMatchObject({ batteryPct });
    }
  );

  it("F25: accepts a sample without a battery level from an older client", async () => {
    const share = await startShare(tokenA, [memberBId]);
    await publishSample(tokenA, share.id);
    expect(await storedSamples(share.id)).toMatchObject([
      { battery_pct: null },
    ]);
    expect(await a1Location(tokenB)).toMatchObject({
      freshness: "FRESH",
      batteryPct: null,
    });
  });

  it.each([-1, 101, 50.5, "72"])(
    "F25: rejects battery level %p with 400 and stores nothing",
    async (batteryPct) => {
      const share = await startShare(tokenA);
      const response = await request(
        tokenA,
        "PUT",
        `/shares/${share.id}/location`,
        { ...sample(), batteryPct }
      );
      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "VALIDATION_FAILED",
      });
      expect(await storedSamples(share.id)).toHaveLength(0);
    }
  );

  it("F25: shows the battery level only to current recipients of an active share", async () => {
    const share = await startShare(tokenA, [memberBId, memberCId]);
    await publishSample(tokenA, share.id, { ...sample(), batteryPct: 9 });
    expect(await a1Location(tokenB)).toMatchObject({ batteryPct: 9 });
    expect(await a1Location(tokenC)).toMatchObject({ batteryPct: 9 });
    await expectOutsider404(await readLocations(tokenOutsider));

    const removed = await patchShare(tokenA, share.id, {
      visibilityMode: "RECIPIENTS",
      recipients: [memberBId],
    });
    expect(removed.status).toBe(200);
    expect(await a1Location(tokenC)).toBeUndefined();
    expect(await a1Location(tokenB)).toMatchObject({ batteryPct: 9 });

    expect((await stopShare(tokenA, share.id)).status).toBe(204);
    expect(await a1Location(tokenB)).toMatchObject({
      freshness: "SHARING_OFF",
      batteryPct: null,
    });
  });

  it("T15: rejects writes and hides the sample at expiry without a stop signal", async () => {
    serverNow = new Date();
    const share = await startShare(tokenA, [memberBId], 1_000);
    serverNow = new Date(Date.parse(share.expiresAt) - 1);
    const fix = await publishSample(tokenA, share.id);
    expect(await a1Location(tokenB)).toMatchObject({
      shareId: share.id,
      status: "ACTIVE",
      freshness: "FRESH",
      lat: fix.lat,
    });

    serverNow = new Date(share.expiresAt);
    const put = await request(
      tokenA,
      "PUT",
      `/shares/${share.id}/location`,
      sample(2)
    );
    const patch = await patchShare(tokenA, share.id, {
      visibilityMode: "FAMILY",
    });
    for (const response of [put, patch]) {
      expect(response.status).toBe(410);
      expect(await response.json()).toMatchObject({ code: "GONE" });
    }
    expect(await a1Location(tokenB)).toMatchObject({
      shareId: share.id,
      status: "EXPIRED",
      expiresAt: share.expiresAt,
      freshness: "SHARING_OFF",
      lat: null,
      lon: null,
      accuracy: null,
      capturedAt: null,
      receivedAt: null,
    });
    expect(await a1Location(tokenC)).toBeUndefined();

    const next = await startShare(tokenA, [memberBId]);
    expect((await getFamilyLocations(tokenB)).members).toEqual([
      expect.objectContaining({ shareId: next.id, status: "ACTIVE" }),
    ]);
  });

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

  it("stops the old share when the Owner removes the member, so publishing with it writes nothing", async () => {
    const share = await startShare(tokenA, [memberBId]);
    const fix = await publishSample(tokenA, share.id);
    expect(await a1Location(tokenB)).toMatchObject({ lat: fix.lat });
    const before = await storedSamples(share.id);

    // Real revocation path, unlike deactivateA1 above: the lifecycle
    // transaction runs the location revocation step for the removed member.
    const removed = await request(
      tokenOwner,
      "DELETE",
      `/families/${familyId}/members/${memberAId}`,
      { requestId: crypto.randomUUID() }
    );
    expect(removed.status).toBe(204);

    const stopped = await app.prisma.locationShare.findUnique({
      where: { id: share.id },
    });
    expect(stopped?.state).toBe("STOPPED");
    expect(stopped?.revoked_at).not.toBeNull();

    // The old share_id and old JWT now get the protected 404, and the
    // rejected publish writes no sample.
    const response = await request(
      tokenA,
      "PUT",
      `/shares/${share.id}/location`,
      sample(2)
    );
    await expectOutsider404(response);
    expect(await storedSamples(share.id)).toEqual(before);
    expect(await a1Location(tokenB)).toBeUndefined();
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

  it("stores exactly one row when the same clientSampleId is published concurrently", async () => {
    const share = await startShare(tokenA);
    const body = sample(1);

    // The share-row lock serializes the two transactions; the loser hits the
    // (share_id, client_sample_id) dedup and gets the same silent 204.
    const [first, second] = await Promise.all([
      request(tokenA, "PUT", `/shares/${share.id}/location`, body),
      request(tokenA, "PUT", `/shares/${share.id}/location`, {
        ...body,
        lat: 0.5,
      }),
    ]);
    expect(first.status).toBe(204);
    expect(second.status).toBe(204);

    const samples = await storedSamples(share.id);
    expect(samples).toHaveLength(1);
    expect(samples[0].client_sample_id).toBe(body.sampleId);
    expect(samples[0].seq).toBe(1);
  });

  it("keeps seq 10 as the stored latest when seq 9 and 10 publish concurrently", async () => {
    const share = await startShare(tokenA);
    const seq9 = { ...sample(9), lat: 9.125 };
    const seq10 = { ...sample(10), lat: 10.125 };

    const [r9, r10] = await Promise.all([
      request(tokenA, "PUT", `/shares/${share.id}/location`, seq9),
      request(tokenA, "PUT", `/shares/${share.id}/location`, seq10),
    ]);
    expect(r9.status).toBe(204);
    expect(r10.status).toBe(204);

    const samples = await storedSamples(share.id);
    // Exactly one row per clientSampleId, and the seq 10 row is always
    // stored: seq 9 either commits first and is superseded by seq 10, or is
    // discarded as stale. last_seq ending at 9 would mean the guard let a
    // stale write move it backwards.
    expect(new Set(samples.map((s) => s.client_sample_id)).size).toBe(
      samples.length
    );
    expect(samples.map((s) => s.seq)).toContain(10);
    expect(await a1Location(tokenB)).toMatchObject({
      lat: 10.125,
      freshness: "FRESH",
    });
    const after = await app.prisma.locationShare.findUnique({
      where: { id: share.id },
    });
    expect(after?.last_seq).toBe(10);

    // A stale sample arriving afterwards changes neither the visible latest
    // sample nor its freshness, and writes no new row.
    await publishSample(tokenA, share.id, { ...sample(8), lat: 8.125 });
    expect(await a1Location(tokenB)).toMatchObject({
      lat: 10.125,
      freshness: "FRESH",
    });
    expect(await storedSamples(share.id)).toEqual(samples);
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
