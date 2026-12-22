import { createPublishedApiDocument } from "../src/configure-swagger.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

const placeInput = {
  name: "Synthetic home",
  lat: 0,
  lon: 0,
  radius: 100,
  visibility: "SHARED",
};

describe("Saved Places and Manual Check-ins (W3-T6, T07)", () => {
  let api: TestApp;
  let base: string;
  let owner: string;
  let member: string;

  beforeAll(async () => {
    api = await startTestApp();
  });
  afterAll(async () => {
    await api?.close();
  });
  beforeEach(async () => {
    const a = await createUser(api.prisma);
    const b = await createUser(api.prisma);
    const family = await createFamily(api.prisma, { owner: a, members: [b] });
    base = `/v1/families/${family.id}`;
    owner = await loginAs(api.url, a);
    member = await loginAs(api.url, b);
  });

  function send(method: string, path: string, token = owner, body?: object) {
    return fetch(api.url + base + path, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body && { "Content-Type": "application/json" }),
      },
      body: body && JSON.stringify(body),
    });
  }

  async function createPlace(visibility = "SHARED") {
    const response = await send("POST", "/places", owner, {
      ...placeInput,
      visibility,
    });
    expect(response.status).toBe(201);
    return (await response.json()) as { id: string };
  }

  it("records MANUAL IN and OUT, computes verification, and pages the timeline", async () => {
    const { id: placeId } = await createPlace();
    const expectedIds = new Set<string>();
    for (const [type, fix, verification] of [
      ["IN", { lat: 0, lon: 0.0005, accuracy: 100 }, "VERIFIED"],
      ["OUT", { lat: 0, lon: 0, accuracy: 10 }, "VERIFIED"],
      ["IN", { lat: 0, lon: 0.001, accuracy: 10 }, "UNVERIFIED"],
      ["IN", { lat: 0, lon: 0, accuracy: 101 }, "UNVERIFIED"],
      ["OUT", { lat: 0, lon: 0 }, "UNVERIFIED"],
      ["IN", {}, "UNVERIFIED"],
    ] as const) {
      const response = await send("POST", "/checkins", owner, {
        placeId,
        requestId: crypto.randomUUID(),
        type,
        source: "MANUAL",
        ...fix,
        verification: "VERIFIED",
      });
      expect(response.status).toBe(201);
      const event = await response.json();
      expect(event).toMatchObject({
        placeId,
        source: "MANUAL",
        type,
        verification,
      });
      expectedIds.add(event.id);
    }

    let cursor: string | null = null;
    const events = [];
    do {
      const response: Response = await send(
        "GET",
        `/checkins?limit=2${cursor ? `&cursor=${cursor}` : ""}`,
        member
      );
      expect(response.status).toBe(200);
      const page = await response.json();
      expect(page.items).toHaveLength(2);
      events.push(...page.items);
      cursor = page.nextCursor;
    } while (cursor && events.length < 6);
    expect(cursor).toBeNull();
    expect(events).toHaveLength(6);
    expect(new Set(events.map(({ id }) => id))).toEqual(expectedIds);
    expect(
      events.filter(
        ({ source, verification }) =>
          source === "MANUAL" && verification === "VERIFIED"
      )
    ).toHaveLength(2);
  });

  it("returns one event and one deduplicated notification for concurrent retries", async () => {
    const { id: placeId } = await createPlace();
    const body = {
      placeId,
      requestId: crypto.randomUUID(),
      type: "IN",
      source: "MANUAL",
    };
    const responses = await Promise.all([
      send("POST", "/checkins", owner, body),
      send("POST", "/checkins", owner, body),
    ]);
    expect(responses.map(({ status }) => status).sort()).toEqual([200, 201]);
    const [first, second] = await Promise.all(
      responses.map((response) => response.json())
    );
    expect(first).toEqual(second);
    expect(await api.prisma.checkin.count()).toBe(1);
    expect(
      await api.prisma.notification.count({
        where: { dedup_key: `CHECKIN_CREATED:${first.id}` },
      })
    ).toBe(1);
  });

  it("keeps a private place and its event within the creator's audience", async () => {
    const { id } = await createPlace("PRIVATE");
    const path = `/places/${id}`;
    expect(await (await send("GET", "/places", member)).json()).toEqual([]);
    for (const [method, body] of [
      ["GET", undefined],
      ["PATCH", { name: "Changed" }],
      ["DELETE", undefined],
    ] as const) {
      await expectOutsider404(await send(method, path, member, body));
    }
    const checkin = {
      placeId: id,
      requestId: crypto.randomUUID(),
      type: "IN",
      source: "MANUAL",
    };
    await expectOutsider404(await send("POST", "/checkins", member, checkin));
    expect((await send("POST", "/checkins", owner, checkin)).status).toBe(201);
    expect(await (await send("GET", "/checkins", member)).json()).toEqual({
      items: [],
      nextCursor: null,
    });
    expect(await api.prisma.notification.count()).toBe(0);
    expect(
      (await send("PATCH", path, owner, { visibility: "SHARED" })).status
    ).toBe(200);
    expect(await (await send("GET", "/checkins", member)).json()).toEqual({
      items: [],
      nextCursor: null,
    });
    expect((await send("DELETE", path)).status).toBe(204);
    await expectOutsider404(await send("GET", path));
  });

  it("redacts the place from another author's timeline and replay after it becomes private", async () => {
    const { id: placeId } = await createPlace();
    const body = {
      placeId,
      requestId: crypto.randomUUID(),
      type: "IN",
      source: "MANUAL",
    };
    const original = await send("POST", "/checkins", member, body);
    expect(original.status).toBe(201);
    const { id } = await original.json();
    const update = await send("PATCH", `/places/${placeId}`, owner, {
      visibility: "PRIVATE",
    });
    expect(update.status).toBe(200);
    const timeline = await send("GET", "/checkins", member);
    expect(await timeline.json()).toMatchObject({
      items: [{ id, placeId: null }],
    });
    const replay = await send("POST", "/checkins", member, body);
    expect(replay.status).toBe(200);
    expect(await replay.json()).toMatchObject({ id, placeId: null });
    await expectOutsider404(await send("GET", `/checkins?cursor=${id}`));
  });

  it("validates coordinates, radius, names and rejects duplicates in the same audience", async () => {
    for (const patch of [
      { lat: 91 },
      { lon: -181 },
      { lat: "0" },
      { radius: 0 },
      { radius: 1.5 },
      { name: " " },
    ]) {
      expect(
        (await send("POST", "/places", owner, { ...placeInput, ...patch }))
          .status
      ).toBe(400);
    }
    const { id } = await createPlace();
    expect((await send("GET", `/places/${id}`, member)).status).toBe(200);
    expect(
      (
        await send("POST", "/places", member, {
          ...placeInput,
          name: " SYNTHETIC HOME ",
        })
      ).status
    ).toBe(409);
    expect(
      (await send("PATCH", `/places/${id}`, owner, { radius: null })).status
    ).toBe(400);
  });

  it("treats wildcard characters as literal parts of a name", async () => {
    const body = { ...placeInput, name: "Synthetic_100%" };
    expect(
      (
        await send("POST", "/places", owner, {
          ...body,
          name: "Synthetic 100m",
        })
      ).status
    ).toBe(201);
    const response = await send("POST", "/places", owner, body);
    expect(response.status).toBe(201);
    expect(
      (
        await send("POST", "/places", owner, {
          ...body,
          name: body.name.toLowerCase(),
        })
      ).status
    ).toBe(409);
  });

  it("publishes the check-in request and response contract in Swagger", async () => {
    const apiDocument = await createPublishedApiDocument(api.app);
    expect(
      apiDocument.paths["/v1/families/{id}/places/{placeId}"]?.delete
    ).toBeDefined();
    expect(
      apiDocument.paths["/v1/families/{id}/checkins"]?.post?.responses["200"]
    ).toBeDefined();
    expect(
      apiDocument.paths["/v1/families/{id}/checkins"]?.post?.responses["409"]
    ).toMatchObject({ description: "REQUEST_ID_CONFLICT" });
    expect(apiDocument.components?.schemas?.CreateCheckinDto).toMatchObject({
      required: expect.arrayContaining([
        "placeId",
        "requestId",
        "type",
        "source",
      ]),
    });
    expect(
      JSON.stringify(apiDocument.components?.schemas?.CreateCheckinDto)
    ).not.toContain("verification");
  });
});
