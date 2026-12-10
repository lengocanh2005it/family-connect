import { createApiDocument } from "../src/configure-swagger.js";
import type {
  PrivacyOverview,
  DeletionReceipt,
} from "../src/modules/location/application/privacy.repository.js";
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

describe("Profile privacy with PostgreSQL", () => {
  let api: TestApp;
  let owner: TestUser;
  let viewer: TestUser;
  let outsider: TestUser;
  let familyId: string;
  let token: string;
  let outsiderToken: string;

  beforeAll(async () => {
    api = await startTestApp({ env: { RATE_LIMIT_LOGIN_IP: "1000/60" } });
  });
  afterAll(() => api?.close());
  beforeEach(async () => {
    [owner, viewer, outsider] = await Promise.all([
      createUser(api.prisma),
      createUser(api.prisma),
      createUser(api.prisma),
    ]);
    familyId = (await createFamily(api.prisma, { owner, members: [viewer] }))
      .id;
    await createFamily(api.prisma, { owner: outsider });
    token = await loginAs(api.url, owner);
    outsiderToken = await loginAs(api.url, outsider);
  });

  function request(
    path: string,
    body?: unknown,
    access = token,
    version = "2.0.0"
  ) {
    return fetch(`${api.url}/v1${path}`, {
      method: body === undefined ? "GET" : "POST",
      headers: {
        ...clientHeaders,
        "X-Client-Version": version,
        Authorization: `Bearer ${access}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: JSON.stringify(body),
    });
  }
  async function share(recipients?: string[]) {
    const response = await request("/shares", {
      familyId,
      expiry: new Date(Date.now() + 3600000).toISOString(),
      commandId: crypto.randomUUID(),
      recipients,
    });
    expect(response.status).toBe(201);
    return (await response.json()) as { id: string };
  }
  async function overview(): Promise<PrivacyOverview> {
    const response = await request("/me/privacy");
    expect(response.status).toBe(200);
    return response.json() as Promise<PrivacyOverview>;
  }
  async function deletion(
    requestId: string,
    access = token
  ): Promise<DeletionReceipt> {
    const response = await request(
      "/me/deletion-requests",
      { requestId },
      access
    );
    expect(response.status).toBe(200);
    return response.json() as Promise<DeletionReceipt>;
  }

  it("reports active sessions, dynamic audiences and current deduplicated names without private payloads", async () => {
    const familyShare = await share();
    const selected = await share([viewer.id]);
    const expired = await share();
    await api.prisma.locationShare.update({
      where: { id: expired.id },
      data: { expires_at: new Date(0) },
    });
    const newcomer = await createUser(api.prisma, {
      displayName: "New Member",
    });
    await api.prisma.familyMember.create({
      data: { family_id: familyId, user_id: newcomer.id, role: "MEMBER" },
    });
    await api.prisma.profile.update({
      where: { id: viewer.id },
      data: { display_name: "Current name" },
    });
    const current = await overview();
    expect(current.sessions.map((session) => session.id).sort()).toEqual(
      [familyShare.id, selected.id].sort()
    );
    expect(current.viewers).toEqual(
      expect.arrayContaining([
        { userId: viewer.id, displayName: "Current name" },
        { userId: newcomer.id, displayName: "New Member" },
      ])
    );
    expect(current.viewers).toHaveLength(2);
    expect(
      current.sessions.find((session) => session.id === selected.id)?.viewers
    ).toEqual([{ userId: viewer.id, displayName: "Current name" }]);
    expect(
      current.sessions.find((session) => session.id === familyShare.id)?.viewers
    ).toHaveLength(2);
    expect(Number.isFinite(Date.parse(current.updatedAt))).toBe(true);
    expect(JSON.stringify(current)).not.toMatch(
      /email|password|latitude|longitude|capturedAt/
    );
    const viewerToken = await loginAs(api.url, viewer);
    expect(
      (await request(`/families/${familyId}/locations`, undefined, viewerToken))
        .status
    ).toBe(200);
    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: viewer.id } },
      data: { status: "INACTIVE" },
    });
    expect((await overview()).viewers).toEqual([
      { userId: newcomer.id, displayName: "New Member" },
    ]);
    await expectOutsider404(
      await request(`/families/${familyId}/locations`, undefined, viewerToken)
    );
    await expectOutsider404(
      await request(`/families/${familyId}/locations`, undefined, outsiderToken)
    );
  });

  it("isolates JWT Profiles and refuses attempts to address another Profile", async () => {
    const owned = await share();
    const ownOverview = await request(
      `/me/privacy?profileId=${owner.id}`,
      undefined,
      outsiderToken
    );
    expect(await ownOverview.json()).toMatchObject({
      sessions: [],
      viewers: [],
    });
    await expectOutsider404(
      await request(`/me/${owner.id}/privacy`, undefined, outsiderToken)
    );
    expect(
      (
        await request(
          "/me/sharing/stop-all",
          { commandId: crypto.randomUUID(), profileId: owner.id },
          outsiderToken
        )
      ).status
    ).toBe(204);
    expect(
      await api.prisma.locationShare.findUnique({ where: { id: owned.id } })
    ).toMatchObject({ state: "ACTIVE" });
    await expectOutsider404(
      await request(`/shares/${owned.id}/stop`, {}, outsiderToken)
    );
    const requestId = crypto.randomUUID();
    await deletion(requestId);
    await api.prisma.dataDeletionRequest.update({
      where: {
        profile_id_request_id: { profile_id: owner.id, request_id: requestId },
      },
      data: { state: "RESOLVED", resolved_at: new Date() },
    });
    expect(await deletion(requestId, outsiderToken)).toMatchObject({
      state: "PENDING",
      resolvedAt: null,
    });
    expect(await api.prisma.dataDeletionRequest.count()).toBe(2);
  });

  it("removes viewers and location payloads when the sharing Profile leaves its Family", async () => {
    await share();
    const viewerToken = await loginAs(api.url, viewer);
    expect((await overview()).viewers).toHaveLength(1);
    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: owner.id } },
      data: { status: "INACTIVE" },
    });
    expect((await overview()).viewers).toEqual([]);
    const response = await request(
      `/families/${familyId}/locations`,
      undefined,
      viewerToken
    );
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({
      familyId,
      members: [],
      serverTime: expect.any(String),
    });
  });

  it("atomically stops multiple devices, retries and empty sets while preserving later consent", async () => {
    await Promise.all([share(), share()]);
    const commandId = crypto.randomUUID();
    const results = await Promise.all(
      Array.from({ length: 4 }, () =>
        request("/me/sharing/stop-all", { commandId })
      )
    );
    for (const response of results) {
      expect(response.status).toBe(204);
      expect(await response.text()).toBe("");
    }
    expect(
      await api.prisma.locationShare.count({ where: { state: "STOPPED" } })
    ).toBe(2);
    expect(await api.prisma.stopAllSharingCommand.count()).toBe(1);
    expect((await overview()).sessions).toEqual([]);
    const later = await share();
    expect((await request("/me/sharing/stop-all", { commandId })).status).toBe(
      204
    );
    expect((await overview()).sessions.map((session) => session.id)).toEqual([
      later.id,
    ]);
    expect(
      (
        await request("/me/sharing/stop-all", {
          commandId: crypto.randomUUID(),
        })
      ).status
    ).toBe(204);
    expect(
      (
        await request("/me/sharing/stop-all", {
          commandId: crypto.randomUUID(),
        })
      ).status
    ).toBe(204);
  });

  it("rolls back revocation when command recording fails", async () => {
    await Promise.all([share(), share()]);
    await api.prisma.$executeRawUnsafe(
      `CREATE FUNCTION privacy_test_fail() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic failure'; END $$`
    );
    await api.prisma.$executeRawUnsafe(
      `CREATE TRIGGER privacy_test_failure BEFORE INSERT ON stop_all_sharing_commands FOR EACH ROW EXECUTE FUNCTION privacy_test_fail()`
    );
    try {
      expect(
        (
          await request("/me/sharing/stop-all", {
            commandId: crypto.randomUUID(),
          })
        ).status
      ).toBe(500);
      expect(
        await api.prisma.locationShare.count({ where: { state: "ACTIVE" } })
      ).toBe(2);
      expect(await api.prisma.stopAllSharingCommand.count()).toBe(0);
    } finally {
      await api.prisma.$executeRawUnsafe(
        `DROP TRIGGER privacy_test_failure ON stop_all_sharing_commands`
      );
      await api.prisma.$executeRawUnsafe(`DROP FUNCTION privacy_test_fail()`);
    }
  });

  it("cuts off stored location reads and new uploads immediately after stop confirmation", async () => {
    const owned = await share();
    const viewerToken = await loginAs(api.url, viewer);
    const sample = {
      sampleId: crypto.randomUUID(),
      seq: 1,
      lat: 0.125,
      lon: -140.25,
      accuracy: 10,
      capturedAt: new Date().toISOString(),
    };
    const publish = () =>
      fetch(`${api.url}/v1/shares/${owned.id}/location`, {
        method: "PUT",
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${token}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(sample),
      });
    expect((await publish()).status).toBe(204);
    const read = () =>
      request(`/families/${familyId}/locations`, undefined, viewerToken);
    expect(await (await read()).json()).toMatchObject({
      members: [{ lat: sample.lat }],
    });
    expect(
      (
        await request("/me/sharing/stop-all", {
          commandId: crypto.randomUUID(),
        })
      ).status
    ).toBe(204);
    expect(await (await read()).json()).toMatchObject({
      members: [{ freshness: "SHARING_OFF", lat: null, lon: null }],
    });
    expect((await publish()).status).toBe(410);
    expect(await api.prisma.locationSample.count()).toBe(1);
  });

  it("serializes concurrent create and distinct stop commands on the Profile", async () => {
    await share();
    const commandId = crypto.randomUUID();
    const [created, stopped] = await Promise.all([
      share(),
      request("/me/sharing/stop-all", { commandId }),
    ]);
    expect(stopped.status).toBe(204);
    const stored = await api.prisma.locationShare.findUniqueOrThrow({
      where: { id: created.id },
    });
    expect(["ACTIVE", "STOPPED"]).toContain(stored.state);
    expect((await request("/me/sharing/stop-all", { commandId })).status).toBe(
      204
    );
    expect(
      await api.prisma.locationShare.findUniqueOrThrow({
        where: { id: created.id },
      })
    ).toEqual(stored);
    const responses = await Promise.all([
      request("/me/sharing/stop-all", { commandId: crypto.randomUUID() }),
      request("/me/sharing/stop-all", { commandId: crypto.randomUUID() }),
    ]);
    expect(responses.map((response) => response.status)).toEqual([204, 204]);
    expect(
      await api.prisma.locationShare.count({ where: { state: "ACTIVE" } })
    ).toBe(0);
  });

  it("keeps one pending deletion request, remembers aliases after resolution and never deletes", async () => {
    const requestIds = Array.from({ length: 4 }, () => crypto.randomUUID());
    const receipts = await Promise.all(
      requestIds.map((requestId) => deletion(requestId))
    );
    expect(new Set(receipts.map((receipt) => receipt.requestId)).size).toBe(1);
    const receipt = receipts[0];
    expect(receipt).toMatchObject({ state: "PENDING", resolvedAt: null });
    await api.prisma.dataDeletionRequest.update({
      where: {
        profile_id_request_id: {
          profile_id: owner.id,
          request_id: receipt.requestId,
        },
      },
      data: { state: "RESOLVED", resolved_at: new Date() },
    });
    const next = await deletion(crypto.randomUUID());
    expect(next.requestId).not.toBe(receipt.requestId);
    for (const requestId of requestIds)
      expect(await deletion(requestId)).toMatchObject({
        requestId: receipt.requestId,
        state: "RESOLVED",
      });
    expect(await api.prisma.dataDeletionRequest.count()).toBe(2);
    expect((await request("/me")).status).toBe(200);
    await api.prisma.profile.delete({ where: { id: owner.id } });
    expect(await api.prisma.dataDeletionRequestKey.count()).toBe(0);
    expect(await api.prisma.dataDeletionRequest.count()).toBe(0);
  });

  it.each(["absent", "ended", "expired"])(
    "requires active Auth Sessions (%s)",
    async (state) => {
      if (state !== "absent")
        await api.prisma.authSession.updateMany({
          where: { profile_id: owner.id },
          data:
            state === "ended"
              ? { ended_at: new Date() }
              : { expires_at: new Date(0) },
        });
      const access = state === "absent" ? "" : token;
      for (const [path, body] of [
        ["/me/privacy", undefined],
        ["/me/sharing/stop-all", { commandId: crypto.randomUUID() }],
        ["/me/deletion-requests", { requestId: crypto.randomUUID() }],
      ] as const)
        expect((await request(path, body, access)).status).toBe(401);
    }
  );

  it("validates UUIDs and keeps only revoke operations available to old clients", async () => {
    const owned = await share();
    expect(
      (await request("/me/privacy", undefined, token, "0.1.0")).status
    ).toBe(426);
    expect(
      (
        await request(
          "/me/deletion-requests",
          { requestId: crypto.randomUUID() },
          token,
          "0.1.0"
        )
      ).status
    ).toBe(426);
    expect(
      (await request(`/shares/${owned.id}/stop`, {}, token, "0.1.0")).status
    ).toBe(204);
    expect(
      (
        await request(
          "/me/sharing/stop-all",
          { commandId: crypto.randomUUID() },
          token,
          "0.1.0"
        )
      ).status
    ).toBe(204);
    for (const [path, body] of [
      ["/me/sharing/stop-all", { commandId: "bad" }],
      ["/me/deletion-requests", { requestId: "bad" }],
    ] as const) {
      const response = await request(path, body);
      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "VALIDATION_FAILED",
        message: expect.any(String),
      });
    }
    expect((await request("/shares/bad/stop", {}, token, "0.1.0")).status).toBe(
      400
    );
    expect(
      (
        await request(
          "/me/sharing/stop-all",
          { commandId: crypto.randomUUID() },
          "",
          "0.1.0"
        )
      ).status
    ).toBe(401);
  });

  it("publishes the mounted Swagger contract before Kotlin consumers", () => {
    const document = createApiDocument(api.app);
    expect(
      document.paths["/v1/me/privacy"]?.get?.responses["200"]
    ).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/PrivacyOverviewDto"
    );
    expect(
      document.paths["/v1/me/sharing/stop-all"]?.post?.responses["204"]
    ).not.toHaveProperty("content");
    expect(
      document.paths["/v1/me/deletion-requests"]?.post?.responses["200"]
    ).toHaveProperty(
      "content.application/json.schema.$ref",
      "#/components/schemas/DeletionReceiptDto"
    );
    expect(
      document.paths["/v1/shares/{id}/stop"]?.post?.responses["400"]
    ).toBeDefined();
    expect(document.components?.schemas?.PrivacyOverviewDto).toMatchObject({
      required: ["sessions", "viewers", "updatedAt"],
    });
    for (const route of [
      "/v1/me/privacy",
      "/v1/me/sharing/stop-all",
      "/v1/me/deletion-requests",
    ]) {
      const operation =
        document.paths[route]?.get ?? document.paths[route]?.post;
      expect(operation?.security).toEqual([{ bearer: [] }]);
      expect(operation?.responses["401"]).toBeDefined();
    }
  });
});
