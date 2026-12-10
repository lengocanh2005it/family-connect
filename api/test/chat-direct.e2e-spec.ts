import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

describe("Direct messages (F17)", () => {
  let api: TestApp;

  beforeAll(async () => {
    // Each case logs in four users; keep the login limit out of the way.
    api = await startTestApp({ env: { RATE_LIMIT_LOGIN_IP: "1000/60" } });
  });

  afterAll(async () => {
    await api?.close();
  });

  const call = (
    token: string,
    path: string,
    body?: unknown,
    method = body === undefined ? "GET" : "POST"
  ) =>
    fetch(`${api.url}/v1${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  /** Alice, Bob and Carol share a family; Mallory owns another. */
  async function family() {
    const [alice, bob, carol, mallory] = await Promise.all(
      ["Alice", "Bob", "Carol", "Mallory"].map((displayName) =>
        createUser(api.prisma, { displayName })
      )
    );
    const home = await createFamily(api.prisma, {
      owner: alice!,
      members: [bob!, carol!],
    });
    const away = await createFamily(api.prisma, { owner: mallory! });
    const [aliceToken, bobToken, carolToken, malloryToken] = await Promise.all(
      [alice!, bob!, carol!, mallory!].map((user) => loginAs(api.url, user))
    );
    const open = (token: string, userId: string) =>
      call(token, `/families/${home.id}/conversations/direct`, { userId });
    return {
      alice: alice!,
      bob: bob!,
      mallory: mallory!,
      home,
      away,
      open,
      aliceToken: aliceToken!,
      bobToken: bobToken!,
      carolToken: carolToken!,
      malloryToken: malloryToken!,
    };
  }

  const setInactive = (familyId: string, userId: string) =>
    api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: userId } },
      data: { status: "INACTIVE" },
    });

  it("gives both users one conversation when they open it at the same time", async () => {
    const { alice, bob, open, aliceToken, bobToken } = await family();

    // Alternating callers insert the two conversation members from both ends at
    // once; this once deadlocked when each request inserted them caller-first.
    const responses = await Promise.all(
      Array.from({ length: 10 }, (_, i) =>
        i % 2 === 0 ? open(aliceToken, bob.id) : open(bobToken, alice.id)
      )
    );

    expect(responses.map((r) => r.status)).toEqual(Array(10).fill(200));
    const bodies = await Promise.all(responses.map((r) => r.json()));
    expect(new Set(bodies.map((b: { id: string }) => b.id)).size).toBe(1);
    expect(bodies[0]).toMatchObject({ type: "DIRECT", peerUserId: bob.id });
    expect(bodies[1]).toMatchObject({ peerUserId: alice.id });
    expect(await api.prisma.conversation.count()).toBe(1);
    expect(await api.prisma.conversationMember.count()).toBe(2);
  });

  it("lets the pair chat and keeps a third family member out", async () => {
    const { bob, open, aliceToken, bobToken, carolToken } = await family();
    const dm = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };
    const messages = `/conversations/${dm.id}/messages`;

    const sent = await call(aliceToken, messages, {
      clientMessageId: crypto.randomUUID(),
      body: "just us",
    });
    expect(sent.status).toBe(201);
    const history = await call(bobToken, messages);
    expect(await history.json()).toMatchObject({
      items: [{ body: "just us" }],
    });

    await expectOutsider404(await call(carolToken, messages));
    await expectOutsider404(
      await call(carolToken, messages, {
        clientMessageId: crypto.randomUUID(),
        body: "hello?",
      })
    );
  });

  it("answers an upper-case user id with the canonical peer id", async () => {
    const { bob, open, aliceToken } = await family();
    const lower = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };

    const response = await open(aliceToken, bob.id.toUpperCase());

    expect(response.status).toBe(200);
    const dm = (await response.json()) as { id: string; peerUserId: string };
    // The id GET /families/:id/members returns, so the client has one key per peer.
    expect(dm).toMatchObject({ id: lower.id, peerUserId: bob.id });
  });

  it("hides DMs from a user of another family", async () => {
    const { alice, bob, mallory, away, open, aliceToken, malloryToken } =
      await family();
    const dm = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };

    await expectOutsider404(await open(malloryToken, alice.id));
    // Mallory's own family does not make Alice reachable either.
    await expectOutsider404(
      await call(malloryToken, `/families/${away.id}/conversations/direct`, {
        userId: alice.id,
      })
    );
    await expectOutsider404(await open(aliceToken, mallory.id));
    await expectOutsider404(
      await call(malloryToken, `/conversations/${dm.id}/messages`)
    );
    expect(await api.prisma.conversation.count()).toBe(1);
  });

  it("closes a DM to a member whose Family Membership becomes inactive", async () => {
    const { alice, bob, home, open, aliceToken, bobToken } = await family();
    const dm = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };
    const messages = `/conversations/${dm.id}/messages`;
    expect((await call(bobToken, messages)).status).toBe(200);

    await setInactive(home.id, bob.id);

    await expectOutsider404(await call(bobToken, messages));
    await expectOutsider404(await open(bobToken, alice.id));
    // Alice cannot open a new DM with an inactive member either.
    await expectOutsider404(await open(aliceToken, bob.id));
  });

  it("closes a DM to a member who left it", async () => {
    const { bob, open, aliceToken, bobToken } = await family();
    const dm = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };

    await api.prisma.conversationMember.update({
      where: {
        conversation_id_user_id: { conversation_id: dm.id, user_id: bob.id },
      },
      data: { left_at: new Date() },
    });

    await expectOutsider404(
      await call(bobToken, `/conversations/${dm.id}/messages`)
    );
  });

  it("opens a new DM after a rejoin and keeps the archived one closed", async () => {
    const { alice, bob, home, open, aliceToken, bobToken } = await family();
    const archived = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };
    const oldMessages = `/conversations/${archived.id}/messages`;
    await call(aliceToken, oldMessages, {
      clientMessageId: crypto.randomUUID(),
      body: "before you left",
    });
    // The Owner removes Bob, which archives the DM (#30), and Bob rejoins.
    const removed = await call(
      aliceToken,
      `/families/${home.id}/members/${bob.id}`,
      { requestId: crypto.randomUUID() },
      "DELETE"
    );
    expect(removed.status).toBe(204);
    const invite = await call(aliceToken, `/families/${home.id}/invites`, {});
    const { token } = (await invite.json()) as { token: string };
    expect((await call(bobToken, "/invites/claim", { token })).status).toBe(
      201
    );

    const reopened = await open(bobToken, alice.id);

    expect(reopened.status).toBe(200);
    const fresh = (await reopened.json()) as { id: string };
    expect(fresh).toMatchObject({ type: "DIRECT", peerUserId: alice.id });
    expect(fresh.id).not.toBe(archived.id);
    // Both sides land in the same new conversation, and it starts empty.
    expect(await (await open(aliceToken, bob.id)).json()).toMatchObject({
      id: fresh.id,
    });
    const history = await call(bobToken, `/conversations/${fresh.id}/messages`);
    expect(await history.json()).toMatchObject({ items: [] });
    // Alice keeps the archived history but cannot add to it.
    const kept = await call(aliceToken, oldMessages);
    expect(await kept.json()).toMatchObject({
      items: [{ body: "before you left" }],
    });
    await expectOutsider404(
      await call(aliceToken, oldMessages, {
        clientMessageId: crypto.randomUUID(),
        body: "anyone here?",
      })
    );
    // The archived conversation stays closed to the member who left.
    await expectOutsider404(await call(bobToken, oldMessages));
    await expectOutsider404(
      await call(bobToken, oldMessages, {
        clientMessageId: crypto.randomUUID(),
        body: "am I back?",
      })
    );
  });

  it("rejects a DM with yourself", async () => {
    const { alice, open, aliceToken } = await family();

    expect((await open(aliceToken, alice.id)).status).toBe(400);
  });
});
