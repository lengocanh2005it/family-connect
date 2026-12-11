import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

// F20 help messages: a request for help a member writes to the family. It is
// an ordinary chat message with the family's access rules and idempotent send.
describe("Help messages (F20)", () => {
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
  const help = (fields: object = {}) => ({
    clientMessageId: crypto.randomUUID(),
    type: "HELP",
    body: "Please call me",
    ...fields,
  });
  const history = async (token: string, messages: string) =>
    ((await (await call(token, messages)).json()) as { items: unknown[] })
      .items;

  const inbox = async (token: string) =>
    (
      (await (await call(token, "/notifications")).json()) as {
        items: unknown[];
      }
    ).items;

  /**
   * HELP_REQUESTED rows stored for a user, also those the inbox would hide.
   * The inbox filters by active membership at read time, so only the stored
   * count shows that no row was written in the first place.
   */
  const storedHelpRows = (recipientId: string) =>
    api.prisma.notification.count({
      where: { recipient_id: recipientId, event_type: "HELP_REQUESTED" },
    });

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
    return {
      direct: `/families/${home.id}/conversations/direct`,
      bobId: bob!.id,
      malloryId: mallory!.id,
      messages: `/conversations/${group.id}/messages`,
      leave: `/families/${home.id}/leave`,
      aliceToken: aliceToken!,
      bobToken: bobToken!,
      malloryToken: malloryToken!,
    };
  }

  // One test for both shapes: each groupChat() logs three users in, and the
  // login rate limit allows only so many per suite.
  it("delivers the text to the family, with and without a location snapshot", async () => {
    const { messages, aliceToken, bobToken } = await groupChat();

    const withLocation = await call(
      aliceToken,
      messages,
      help({ location: snapshot })
    );
    const textOnly = await call(aliceToken, messages, help({ body: "Thanks" }));

    expect([withLocation.status, textOnly.status]).toEqual([201, 201]);
    const stored = { type: "HELP", body: "Please call me", location: snapshot };
    expect(await withLocation.json()).toMatchObject(stored);
    expect(await history(bobToken, messages)).toEqual([
      expect.objectContaining({ type: "HELP", body: "Thanks", location: null }),
      expect.objectContaining(stored),
    ]);
  });

  it("stores one message and one inbox notification of its own for a duplicate send, also when the duplicates race", async () => {
    const { messages, aliceToken, bobToken, malloryToken, malloryId } =
      await groupChat();
    const message = help({ location: snapshot });

    const responses = await Promise.all(
      Array.from({ length: 4 }, () => call(aliceToken, messages, message))
    );
    const retry = await call(aliceToken, messages, message);

    expect([...responses, retry].map((r) => r.status)).toEqual(
      Array(5).fill(201)
    );
    const ids = await Promise.all(
      [...responses, retry].map(
        async (r) => ((await r.json()) as { id: string }).id
      )
    );
    expect(new Set(ids).size).toBe(1);
    expect(await history(aliceToken, messages)).toHaveLength(1);
    // The inbox (F19) has one row of its own for the other member, about the
    // message, and nothing for the sender or another family.
    const conversationId = messages.split("/")[2];
    expect(await inbox(bobToken)).toEqual([
      expect.objectContaining({
        type: "HELP_REQUESTED",
        entityType: "MESSAGE",
        entityId: ids[0],
        parentId: conversationId,
        count: 1,
        readAt: null,
      }),
    ]);
    expect(await inbox(aliceToken)).toEqual([]);
    expect(await inbox(malloryToken)).toEqual([]);

    // Never grouped: a second help message is a second row, and ordinary
    // messages collapse into their own GROUP_MESSAGES row beside them.
    const second = (await (
      await call(aliceToken, messages, help({ body: "Still here" }))
    ).json()) as { id: string };
    for (const body of ["one", "two"]) {
      await call(aliceToken, messages, {
        clientMessageId: crypto.randomUUID(),
        body,
      });
    }
    const rows = (await inbox(bobToken)) as {
      type: string;
      entityId: string;
      count: number;
    }[];
    expect(
      rows.map(({ type, entityId, count }) => ({ type, entityId, count }))
    ).toEqual(
      expect.arrayContaining([
        { type: "HELP_REQUESTED", entityId: ids[0], count: 1 },
        { type: "HELP_REQUESTED", entityId: second.id, count: 1 },
        { type: "GROUP_MESSAGES", entityId: conversationId, count: 2 },
      ])
    );
    expect(rows).toHaveLength(3);

    // Opening the chat reads them, like the other rows about the conversation.
    const read = await call(
      bobToken,
      `/conversations/${conversationId}/read`,
      {}
    );
    expect(read.status).toBe(204);
    expect(
      ((await inbox(bobToken)) as { readAt: string | null }[]).every(
        (row) => row.readAt !== null
      )
    ).toBe(true);

    // A help message after that is a new unread row, and a replay of a read
    // one adds nothing.
    await call(aliceToken, messages, help({ body: "One more" }));
    await call(aliceToken, messages, message);
    const after = (await inbox(bobToken)) as {
      type: string;
      readAt: string | null;
    }[];
    expect(after.filter((row) => row.type === "HELP_REQUESTED")).toHaveLength(
      3
    );
    expect(after.filter((row) => row.readAt === null)).toEqual([
      expect.objectContaining({ type: "HELP_REQUESTED", count: 1 }),
    ]);
    // Still nothing for the sender or for another family, shown or stored.
    expect(await inbox(aliceToken)).toEqual([]);
    expect(await inbox(malloryToken)).toEqual([]);
    expect(await storedHelpRows(malloryId)).toBe(0);
  });

  it("answers 409 when the same clientMessageId carries another text or location", async () => {
    const { messages, aliceToken } = await groupChat();
    const message = help({ location: snapshot });
    expect((await call(aliceToken, messages, message)).status).toBe(201);

    const changed = [
      { ...message, body: "Never mind" },
      { ...message, location: { ...snapshot, lat: 10.8 } },
      { ...message, location: null },
      { ...message, type: "TEXT" },
    ];
    for (const body of changed) {
      const response = await call(aliceToken, messages, body);
      expect(response.status).toBe(409);
      expect(await response.json()).toMatchObject({
        code: "CLIENT_MESSAGE_ID_REUSED",
      });
    }
    expect(await history(aliceToken, messages)).toEqual([
      expect.objectContaining({ body: "Please call me", location: snapshot }),
    ]);
  });

  // One test for the three refusals, to stay under the login rate limit.
  it("rejects a help message without text, with a location from the future, or in a direct conversation", async () => {
    const { messages, direct, bobId, aliceToken } = await groupChat();
    const inTenMinutes = new Date(Date.now() + 10 * 60 * 1000).toISOString();

    const blank = await call(aliceToken, messages, help({ body: " " }));
    const future = await call(
      aliceToken,
      messages,
      help({ location: { ...snapshot, capturedAt: inTenMinutes } })
    );

    expect([blank.status, future.status]).toEqual([400, 400]);
    expect(await history(aliceToken, messages)).toEqual([]);

    // A help message is for the whole family: a DM refuses it and stores nothing.
    const dm = (await (
      await call(aliceToken, direct, { userId: bobId })
    ).json()) as { id: string };
    const inDm = await call(
      aliceToken,
      `/conversations/${dm.id}/messages`,
      help()
    );
    expect(inDm.status).toBe(400);
    expect(await inDm.json()).toMatchObject({ code: "VALIDATION_FAILED" });
    expect(
      await history(aliceToken, `/conversations/${dm.id}/messages`)
    ).toEqual([]);
  });

  it("hides the family's help messages from a user of another family", async () => {
    const { messages, aliceToken, malloryToken } = await groupChat();
    await call(aliceToken, messages, help({ location: snapshot }));

    await expectOutsider404(await call(malloryToken, messages));
    await expectOutsider404(
      await call(malloryToken, messages, help({ location: snapshot }))
    );
    expect(await history(aliceToken, messages)).toHaveLength(1);
  });

  it("stops a member who left the family from sending or reading help messages", async () => {
    const { messages, leave, aliceToken, bobToken, bobId } = await groupChat();
    expect((await call(bobToken, messages, help())).status).toBe(201);
    const storedBeforeLeaving = await storedHelpRows(bobId);
    const left = await call(bobToken, leave, {
      requestId: crypto.randomUUID(),
    });
    expect(left.ok).toBe(true);

    await expectOutsider404(await call(bobToken, messages, help()));
    await expectOutsider404(await call(bobToken, messages));
    expect(await history(aliceToken, messages)).toHaveLength(1);

    // The inbox follows membership too: Alice saw Bob's request, and Bob,
    // now outside, sees nothing about the family's later one.
    expect(await inbox(aliceToken)).toEqual([
      expect.objectContaining({ type: "HELP_REQUESTED" }),
    ]);
    expect((await call(aliceToken, messages, help())).status).toBe(201);
    expect(await inbox(bobToken)).toEqual([]);
    // Not just hidden: no row was written for him, so none appears if he
    // rejoins later.
    expect(await storedHelpRows(bobId)).toBe(storedBeforeLeaving);
  });
});
