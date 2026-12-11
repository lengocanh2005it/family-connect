import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

// F18 location messages: a snapshot taken once on the sender's phone, stored
// as sent and never updated, so it can never turn into live tracking (T09).
describe("Location messages (F18, T09)", () => {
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

  const snapshot = {
    lat: 10.762622,
    lon: 106.660172,
    accuracy: 12.5,
    capturedAt: "2026-12-01T08:59:00.000Z",
  };

  /** Alice and Bob share a family and its group chat; Mallory owns another. */
  async function groupChat() {
    const [alice, bob, mallory] = await Promise.all(
      ["Alice", "Bob", "Mallory"].map((displayName) =>
        createUser(api.prisma, { displayName })
      )
    );
    const home = await createFamily(api.prisma, {
      owner: alice!,
      members: [bob!],
    });
    await createFamily(api.prisma, { owner: mallory! });
    const [aliceToken, bobToken, malloryToken] = await Promise.all(
      [alice!, bob!, mallory!].map((user) => loginAs(api.url, user))
    );
    const group = (await (
      await call(aliceToken!, `/families/${home.id}/conversations/group`)
    ).json()) as { id: string };
    const messages = `/conversations/${group.id}/messages`;
    return {
      messages,
      leave: `/families/${home.id}/leave`,
      aliceToken: aliceToken!,
      bobToken: bobToken!,
      malloryToken: malloryToken!,
    };
  }

  it("delivers the snapshot to the family exactly as sent", async () => {
    const { messages, aliceToken, bobToken } = await groupChat();

    const sent = await call(aliceToken, messages, {
      clientMessageId: crypto.randomUUID(),
      type: "LOCATION",
      location: snapshot,
    });

    expect(sent.status).toBe(201);
    expect(await sent.json()).toMatchObject({
      type: "LOCATION",
      body: null,
      location: snapshot,
    });
    const history = (await (await call(bobToken, messages)).json()) as {
      items: unknown[];
    };
    expect(history.items).toEqual([
      expect.objectContaining({ type: "LOCATION", location: snapshot }),
    ]);
  });

  it("never changes a stored snapshot when the same message is resent", async () => {
    const { messages, aliceToken } = await groupChat();
    const clientMessageId = crypto.randomUUID();
    const send = (location: typeof snapshot) =>
      call(aliceToken, messages, {
        clientMessageId,
        type: "LOCATION",
        location,
      });
    expect((await send(snapshot)).status).toBe(201);

    // A retry returns the stored message, even with the same instant written
    // in another zone; a "retry" that moved is refused.
    expect((await send(snapshot)).status).toBe(201);
    const sameInstant = await send({
      ...snapshot,
      capturedAt: "2026-12-01T15:59:00+07:00",
    });
    expect(sameInstant.status).toBe(201);
    expect(await sameInstant.json()).toMatchObject({ location: snapshot });
    const moved = await send({ ...snapshot, lat: 10.8, lon: 106.7 });
    expect(moved.status).toBe(409);
    expect(await moved.json()).toMatchObject({
      code: "CLIENT_MESSAGE_ID_REUSED",
    });

    const history = (await (await call(aliceToken, messages)).json()) as {
      items: unknown[];
    };
    expect(history.items).toEqual([
      expect.objectContaining({ location: snapshot }),
    ]);
  });

  it("keeps text messages as they were, with a null location", async () => {
    const { messages, aliceToken } = await groupChat();

    const sent = await call(aliceToken, messages, {
      clientMessageId: crypto.randomUUID(),
      body: "Dinner at 7?",
    });

    expect(await sent.json()).toMatchObject({
      type: "TEXT",
      body: "Dinner at 7?",
      location: null,
    });
  });

  it("rejects a capture time more than 5 minutes in the future", async () => {
    const { messages, aliceToken } = await groupChat();
    const inTenMinutes = new Date(Date.now() + 10 * 60 * 1000).toISOString();

    const sent = await call(aliceToken, messages, {
      clientMessageId: crypto.randomUUID(),
      type: "LOCATION",
      location: { ...snapshot, capturedAt: inTenMinutes },
    });

    expect(sent.status).toBe(400);
  });

  it("hides the family's snapshots from a user of another family", async () => {
    const { messages, aliceToken, malloryToken } = await groupChat();
    await call(aliceToken, messages, {
      clientMessageId: crypto.randomUUID(),
      type: "LOCATION",
      location: snapshot,
    });

    await expectOutsider404(await call(malloryToken, messages));
    await expectOutsider404(
      await call(malloryToken, messages, {
        clientMessageId: crypto.randomUUID(),
        type: "LOCATION",
        location: snapshot,
      })
    );
    // A malformed snapshot is rejected from the request alone, before any
    // lookup: the 400 is the same for a real conversation and a made-up one,
    // so it tells an outsider nothing.
    const malformed = {
      clientMessageId: crypto.randomUUID(),
      type: "LOCATION",
      location: { ...snapshot, lat: 91 },
    };
    const onReal = await call(malloryToken, messages, malformed);
    const onMadeUp = await call(
      malloryToken,
      `/conversations/${crypto.randomUUID()}/messages`,
      malformed
    );
    expect([onReal.status, onMadeUp.status]).toEqual([400, 400]);
    expect(await onReal.json()).toEqual(await onMadeUp.json());
    // The capture time is checked after membership: an outsider gets 404, not 400.
    const inTenMinutes = new Date(Date.now() + 10 * 60 * 1000).toISOString();
    await expectOutsider404(
      await call(malloryToken, messages, {
        clientMessageId: crypto.randomUUID(),
        type: "LOCATION",
        location: { ...snapshot, capturedAt: inTenMinutes },
      })
    );
  });

  it("stops a member who left the family from sending or reading snapshots", async () => {
    const { messages, leave, aliceToken, bobToken } = await groupChat();
    const send = (token: string) =>
      call(token, messages, {
        clientMessageId: crypto.randomUUID(),
        type: "LOCATION",
        location: snapshot,
      });
    expect((await send(bobToken)).status).toBe(201);

    const left = await call(bobToken, leave, {
      requestId: crypto.randomUUID(),
    });
    expect(left.ok).toBe(true);

    // Leaving closes the group at once (#30): the same 404 an outsider gets.
    await expectOutsider404(await send(bobToken));
    await expectOutsider404(await call(bobToken, messages));
    // What Bob sent before leaving stays in the family's history, unchanged.
    const history = (await (await call(aliceToken, messages)).json()) as {
      items: unknown[];
    };
    expect(history.items).toEqual([
      expect.objectContaining({ type: "LOCATION", location: snapshot }),
    ]);
  });
});
