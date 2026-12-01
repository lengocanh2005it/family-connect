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

  /** Alice, Bob and Carol share a family; Mallory has her own. */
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
    await createFamily(api.prisma, { owner: mallory! });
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

    const responses = await Promise.all([
      open(aliceToken, bob.id),
      open(bobToken, alice.id),
      open(aliceToken, bob.id),
      open(bobToken, alice.id),
    ]);

    expect(responses.map((r) => r.status)).toEqual([200, 200, 200, 200]);
    const bodies = await Promise.all(responses.map((r) => r.json()));
    expect(new Set(bodies.map((b: { id: string }) => b.id)).size).toBe(1);
    expect(bodies[0]).toMatchObject({ type: "DIRECT", peerUserId: bob.id });
    expect(bodies[1]).toMatchObject({ peerUserId: alice.id });
    expect(await api.prisma.conversation.count()).toBe(1);
    expect(await api.prisma.conversationMember.count()).toBe(2);
  });

  it("lets the pair chat and keeps a third family member out", async () => {
    const { bob, home, open, aliceToken, bobToken, carolToken } =
      await family();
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
    const carolList = await call(
      carolToken,
      `/families/${home.id}/conversations/direct`
    );
    expect(await carolList.json()).toEqual([]);
  });

  it("lists the caller's conversations with the other participant", async () => {
    const { bob, home, open, aliceToken } = await family();
    const dm = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };

    const response = await call(
      aliceToken,
      `/families/${home.id}/conversations/direct`
    );

    expect(await response.json()).toEqual([
      expect.objectContaining({ id: dm.id, peerUserId: bob.id }),
    ]);
  });

  it("answers an upper-case user id with the canonical peer id", async () => {
    const { bob, home, open, aliceToken } = await family();

    const response = await open(aliceToken, bob.id.toUpperCase());

    expect(response.status).toBe(200);
    const dm = (await response.json()) as { id: string; peerUserId: string };
    // The same id the list returns, so the client cache has one key per peer.
    expect(dm.peerUserId).toBe(bob.id);
    expect(
      await (
        await call(aliceToken, `/families/${home.id}/conversations/direct`)
      ).json()
    ).toEqual([expect.objectContaining({ id: dm.id, peerUserId: bob.id })]);
  });

  it("hides DMs from a user of another family", async () => {
    const { alice, bob, mallory, home, open, aliceToken, malloryToken } =
      await family();
    const dm = (await (await open(aliceToken, bob.id)).json()) as {
      id: string;
    };

    await expectOutsider404(await open(malloryToken, alice.id));
    await expectOutsider404(await open(aliceToken, mallory.id));
    await expectOutsider404(
      await call(malloryToken, `/families/${home.id}/conversations/direct`)
    );
    await expectOutsider404(
      await call(malloryToken, `/conversations/${dm.id}/messages`)
    );
    expect(await api.prisma.conversation.count()).toBe(1);
  });

  it("closes a DM to a participant whose membership becomes inactive", async () => {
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

  it("closes a DM to a participant who left it", async () => {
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

  it("rejects a DM with yourself", async () => {
    const { alice, open, aliceToken } = await family();

    expect((await open(aliceToken, alice.id)).status).toBe(400);
  });
});
