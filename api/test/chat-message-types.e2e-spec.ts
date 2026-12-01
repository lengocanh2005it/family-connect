import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

// Synthetic coordinates only: no real place of any person.
const SNAPSHOT = {
  lat: 12.5,
  lon: 100.25,
  accuracy: 15,
  // A minute ago on the real clock: the server rejects future fixes.
  capturedAt: new Date(Date.now() - 60_000).toISOString(),
};

describe("Location and photo messages (F18, T09)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    await api?.close();
  });

  const call = (token: string, path: string, body?: unknown) =>
    fetch(`${api.url}/v1${path}`, {
      method: body === undefined ? "GET" : "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  /** Alice and Bob share a family; Mallory has her own. */
  async function chatRoom() {
    const alice = await createUser(api.prisma, { displayName: "Alice" });
    const bob = await createUser(api.prisma, { displayName: "Bob" });
    const mallory = await createUser(api.prisma, { displayName: "Mallory" });
    const family = await createFamily(api.prisma, {
      owner: alice,
      members: [bob],
    });
    await createFamily(api.prisma, { owner: mallory });
    const aliceToken = await loginAs(api.url, alice);
    const group = (await (
      await call(aliceToken, `/families/${family.id}/conversations/group`)
    ).json()) as { id: string };
    return {
      alice,
      group,
      aliceToken,
      bobToken: await loginAs(api.url, bob),
      malloryToken: await loginAs(api.url, mallory),
      messages: `/conversations/${group.id}/messages`,
    };
  }

  const locationMessage = (location: object = SNAPSHOT) => ({
    clientMessageId: crypto.randomUUID(),
    type: "LOCATION",
    location,
  });

  it("delivers a location snapshot to another member exactly as sent", async () => {
    const { alice, aliceToken, bobToken, messages } = await chatRoom();
    const sent = locationMessage();

    const response = await call(aliceToken, messages, sent);

    expect(response.status).toBe(201);
    const stored = (await response.json()) as { id: string };
    expect(stored).toMatchObject({
      senderId: alice.id,
      clientMessageId: sent.clientMessageId,
      type: "LOCATION",
      body: null,
      location: SNAPSHOT,
    });
    const history = (await (await call(bobToken, messages)).json()) as {
      items: unknown[];
    };
    expect(history.items).toEqual([stored]);
  });

  it("keeps a text message without a type working as before", async () => {
    const { aliceToken, messages } = await chatRoom();

    const response = await call(aliceToken, messages, {
      clientMessageId: crypto.randomUUID(),
      body: "Dinner?",
    });

    expect(response.status).toBe(201);
    expect(await response.json()).toMatchObject({
      type: "TEXT",
      body: "Dinner?",
      location: null,
    });
  });

  it.each([
    ["a latitude above 90", { ...SNAPSHOT, lat: 91 }],
    ["a longitude below -180", { ...SNAPSHOT, lon: -180.1 }],
    ["a negative accuracy", { ...SNAPSHOT, accuracy: -5 }],
    ["a capture time that is not a date", { ...SNAPSHOT, capturedAt: "now" }],
    [
      "a capture time an hour in the future",
      { ...SNAPSHOT, capturedAt: new Date(Date.now() + 3.6e6).toISOString() },
    ],
  ])("rejects %s and stores nothing", async (_case, location) => {
    const { aliceToken, messages } = await chatRoom();

    const response = await call(
      aliceToken,
      messages,
      locationMessage(location)
    );

    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({ code: "VALIDATION_FAILED" });
    expect(await api.prisma.message.count()).toBe(0);
  });

  it("never changes a stored snapshot and never starts live tracking (T09)", async () => {
    const { aliceToken, bobToken, messages } = await chatRoom();
    const sent = locationMessage();
    const first = await (await call(aliceToken, messages, sent)).json();

    const retry = await call(aliceToken, messages, sent);
    const moved = await call(aliceToken, messages, {
      ...sent,
      location: {
        ...SNAPSHOT,
        lat: 12.6,
        capturedAt: new Date().toISOString(),
      },
    });

    expect(retry.status).toBe(201);
    expect(await retry.json()).toEqual(first);
    expect(moved.status).toBe(409);
    expect(await moved.json()).toMatchObject({
      code: "CLIENT_MESSAGE_ID_REUSED",
    });
    const history = (await (await call(bobToken, messages)).json()) as {
      items: { location: unknown }[];
    };
    expect(history.items.map(({ location }) => location)).toEqual([SNAPSHOT]);
    expect(await api.prisma.message.count()).toBe(1);
    expect(await api.prisma.locationShare.count()).toBe(0);
  });

  it("hides the conversation from an outsider sending a location", async () => {
    const { malloryToken, messages } = await chatRoom();

    await expectOutsider404(
      await call(malloryToken, messages, locationMessage())
    );
    expect(await api.prisma.message.count()).toBe(0);
  });

  it("rejects a photo until media storage exists (#32)", async () => {
    const { aliceToken, malloryToken, messages } = await chatRoom();
    const photo = {
      clientMessageId: crypto.randomUUID(),
      type: "PHOTO",
      mediaId: crypto.randomUUID(),
    };

    const response = await call(aliceToken, messages, photo);

    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({ code: "VALIDATION_FAILED" });
    await expectOutsider404(await call(malloryToken, messages, photo));
    expect(await api.prisma.message.count()).toBe(0);
  });
});
