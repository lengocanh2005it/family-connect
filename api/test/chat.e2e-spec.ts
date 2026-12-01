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

describe("Family group chat (F16, T13)", () => {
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

  /** A family with Alice (owner) and Bob, plus Mallory from another family. */
  async function chatRoom() {
    const alice = await createUser(api.prisma, { displayName: "Alice" });
    const bob = await createUser(api.prisma, { displayName: "Bob" });
    const mallory = await createUser(api.prisma, { displayName: "Mallory" });
    const family = await createFamily(api.prisma, {
      owner: alice,
      members: [bob],
    });
    await createFamily(api.prisma, { owner: mallory });
    const token = (user: TestUser) => loginAs(api.url, user);
    const aliceToken = await token(alice);
    const group = (await (
      await call(aliceToken, `/families/${family.id}/conversations/group`)
    ).json()) as { id: string };
    return {
      alice,
      bob,
      family,
      group,
      aliceToken,
      bobToken: await token(bob),
      malloryToken: await token(mallory),
    };
  }

  const send = (token: string, conversationId: string, body: object) =>
    call(token, `/conversations/${conversationId}/messages`, body);

  it("creates one group conversation per family, even on concurrent first access", async () => {
    const alice = await createUser(api.prisma);
    const bob = await createUser(api.prisma);
    const family = await createFamily(api.prisma, {
      owner: alice,
      members: [bob],
    });
    const tokens = await Promise.all(
      [alice, bob].map((u) => loginAs(api.url, u))
    );

    const responses = await Promise.all(
      [...tokens, ...tokens].map((t) =>
        call(t, `/families/${family.id}/conversations/group`)
      )
    );

    expect(responses.map((r) => r.status)).toEqual([200, 200, 200, 200]);
    const bodies = await Promise.all(responses.map((r) => r.json()));
    expect(new Set(bodies.map((b: { id: string }) => b.id)).size).toBe(1);
    expect(bodies[0]).toMatchObject({ familyId: family.id, type: "GROUP" });
    expect(await api.prisma.conversation.count()).toBe(1);
  });

  it("stores one message for the same clientMessageId sent twice (T13)", async () => {
    const { group, aliceToken } = await chatRoom();
    const message = { clientMessageId: crypto.randomUUID(), body: "Dinner?" };

    const first = await send(aliceToken, group.id, message);
    const retry = await send(aliceToken, group.id, message);

    expect([first.status, retry.status]).toEqual([201, 201]);
    expect(await retry.json()).toEqual(await first.json());
    expect(await api.prisma.message.count()).toBe(1);
  });

  it("accepts an upper-case conversation id and treats retries as one message", async () => {
    // ParseUUIDPipe accepts upper case; PostgreSQL returns lower case.
    const { bobToken, group } = await chatRoom();
    const message = { clientMessageId: crypto.randomUUID(), body: "Hi" };

    const first = await send(bobToken, group.id.toUpperCase(), message);
    const upperRetry = await send(bobToken, group.id.toUpperCase(), message);
    const lowerRetry = await send(bobToken, group.id, message);

    expect([first, upperRetry, lowerRetry].map((r) => r.status)).toEqual([
      201, 201, 201,
    ]);
    const stored = (await first.json()) as { id: string };
    expect(stored).toMatchObject({ conversationId: group.id });
    expect(await upperRetry.json()).toEqual(stored);
    expect(await lowerRetry.json()).toEqual(stored);
    expect(
      await api.prisma.message.count({ where: { conversation_id: group.id } })
    ).toBe(1);
  });

  it("stores one row when duplicates race", async () => {
    const { group, aliceToken } = await chatRoom();
    const message = { clientMessageId: crypto.randomUUID(), body: "race" };

    const responses = await Promise.all(
      Array.from({ length: 5 }, () => send(aliceToken, group.id, message))
    );

    expect(responses.map((r) => r.status)).toEqual([201, 201, 201, 201, 201]);
    expect(await api.prisma.message.count()).toBe(1);
  });

  it("answers 409 when a clientMessageId is reused with another body", async () => {
    const { group, aliceToken } = await chatRoom();
    const clientMessageId = crypto.randomUUID();
    await send(aliceToken, group.id, { clientMessageId, body: "one" });

    const reused = await send(aliceToken, group.id, {
      clientMessageId,
      body: "two",
    });

    expect(reused.status).toBe(409);
    expect(await reused.json()).toMatchObject({
      code: "CLIENT_MESSAGE_ID_REUSED",
    });
  });

  it("answers 409 when a clientMessageId is reused in another conversation", async () => {
    // The key is (caller, clientMessageId) across all conversations, so a
    // second family's group must not get its own copy.
    const { alice, group, aliceToken } = await chatRoom();
    const otherFamily = await createFamily(api.prisma, { owner: alice });
    const other = (await (
      await call(aliceToken, `/families/${otherFamily.id}/conversations/group`)
    ).json()) as { id: string };
    const message = { clientMessageId: crypto.randomUUID(), body: "same" };
    expect((await send(aliceToken, group.id, message)).status).toBe(201);

    const reused = await send(aliceToken, other.id, message);

    expect(reused.status).toBe(409);
    expect(await reused.json()).toMatchObject({
      code: "CLIENT_MESSAGE_ID_REUSED",
    });
    expect(await api.prisma.message.count()).toBe(1);
    expect(
      await api.prisma.message.count({ where: { conversation_id: other.id } })
    ).toBe(0);
  });

  it("ignores a forged sender and uses the caller from the token", async () => {
    const { group, alice, bobToken, bob } = await chatRoom();

    const response = await send(bobToken, group.id, {
      clientMessageId: crypto.randomUUID(),
      body: "I am Alice",
      senderId: alice.id,
      sender_id: alice.id,
    });

    expect(response.status).toBe(201);
    expect(await response.json()).toMatchObject({ senderId: bob.id });
    expect(await api.prisma.message.findFirstOrThrow()).toMatchObject({
      sender_id: bob.id,
    });
  });

  it("pages history newest first and follows nextCursor to the end", async () => {
    const { group, aliceToken, bobToken } = await chatRoom();
    for (let i = 1; i <= 5; i += 1) {
      await send(i % 2 ? aliceToken : bobToken, group.id, {
        clientMessageId: crypto.randomUUID(),
        body: `m${i}`,
      });
    }

    const bodies: string[] = [];
    let cursor: string | null = null;
    let pages = 0;
    do {
      const query: string = cursor ? `&cursor=${cursor}` : "";
      const response = await call(
        bobToken,
        `/conversations/${group.id}/messages?limit=2${query}`
      );
      expect(response.status).toBe(200);
      const page = (await response.json()) as {
        items: { body: string }[];
        nextCursor: string | null;
      };
      bodies.push(...page.items.map((m) => m.body));
      cursor = page.nextCursor;
      pages += 1;
    } while (cursor);

    expect(bodies).toEqual(["m5", "m4", "m3", "m2", "m1"]);
    expect(pages).toBe(3);
  });

  it("treats a cursor from another conversation as a position only", async () => {
    const mine = await chatRoom();
    const theirs = await chatRoom();
    const say = (token: string, conversationId: string, body: string) =>
      send(token, conversationId, {
        clientMessageId: crypto.randomUUID(),
        body,
      });
    await say(mine.aliceToken, mine.group.id, "mine-old");
    for (const body of ["theirs-1", "theirs-2"]) {
      await say(theirs.aliceToken, theirs.group.id, body);
    }
    await say(mine.aliceToken, mine.group.id, "mine-new");
    // A structurally valid cursor pointing at a message of another family's
    // conversation (between mine-old and mine-new in time).
    const foreign = await call(
      theirs.aliceToken,
      `/conversations/${theirs.group.id}/messages?limit=1`
    );
    const { nextCursor } = (await foreign.json()) as { nextCursor: string };

    const response = await call(
      mine.aliceToken,
      `/conversations/${mine.group.id}/messages?cursor=${nextCursor}`
    );

    expect(response.status).toBe(200);
    const page = (await response.json()) as {
      items: { conversationId: string; body: string }[];
    };
    expect(page.items.map((m) => m.body)).toEqual(["mine-old"]);
    expect(page.items.every((m) => m.conversationId === mine.group.id)).toBe(
      true
    );
  });

  it("rejects a malformed cursor with 400 VALIDATION_FAILED", async () => {
    const { group, aliceToken } = await chatRoom();

    const response = await call(
      aliceToken,
      `/conversations/${group.id}/messages?cursor=not-a-cursor`
    );

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Invalid cursor",
    });
  });

  it("hides every chat route from a user of another family", async () => {
    const { family, group, aliceToken, malloryToken } = await chatRoom();
    await send(aliceToken, group.id, {
      clientMessageId: crypto.randomUUID(),
      body: "family only",
    });

    await expectOutsider404(
      await call(malloryToken, `/families/${family.id}/conversations/group`)
    );
    await expectOutsider404(
      await send(malloryToken, group.id, {
        clientMessageId: crypto.randomUUID(),
        body: "let me in",
      })
    );
    await expectOutsider404(
      await call(malloryToken, `/conversations/${group.id}/messages`)
    );
    expect(await api.prisma.message.count()).toBe(1);
  });

  it("hides the chat from a member once their membership is inactive", async () => {
    const { family, group, bob, bobToken } = await chatRoom();
    const history = `/conversations/${group.id}/messages`;
    expect((await call(bobToken, history)).status).toBe(200);

    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: family.id, user_id: bob.id } },
      data: { status: "INACTIVE" },
    });

    await expectOutsider404(
      await call(bobToken, `/families/${family.id}/conversations/group`)
    );
    await expectOutsider404(
      await send(bobToken, group.id, {
        clientMessageId: crypto.randomUUID(),
        body: "still here?",
      })
    );
    await expectOutsider404(await call(bobToken, history));
  });

  it("answers an unknown conversation exactly like a hidden one", async () => {
    const { aliceToken } = await chatRoom();

    await expectOutsider404(
      await call(aliceToken, `/conversations/${crypto.randomUUID()}/messages`)
    );
  });

  it("requires a token on every chat route", async () => {
    const id = crypto.randomUUID();
    const responses = await Promise.all([
      fetch(`${api.url}/v1/families/${id}/conversations/group`, {
        headers: clientHeaders,
      }),
      fetch(`${api.url}/v1/conversations/${id}/messages`, {
        headers: clientHeaders,
      }),
      fetch(`${api.url}/v1/conversations/${id}/messages`, {
        method: "POST",
        headers: { ...clientHeaders, "Content-Type": "application/json" },
        body: JSON.stringify({ clientMessageId: id, body: "hi" }),
      }),
    ]);

    expect(responses.map((r) => r.status)).toEqual([401, 401, 401]);
  });
});
