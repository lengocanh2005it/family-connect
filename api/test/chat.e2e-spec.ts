import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

const SECRET = "chat-e2e-secret-not-real-at-least-32-bytes";
const NOT_FOUND = { code: "NOT_FOUND", message: "Not found" };
const clientHeaders = {
  "X-Client-Platform": "android",
  "X-Client-Version": "2.0.0",
};

describe("Family group chat (F16, T13)", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  const signer = new JwtService({ secret: SECRET });
  const previousEnv = {
    JWT_SECRET: process.env.JWT_SECRET,
    MIN_SUPPORTED_APP_VERSION: process.env.MIN_SUPPORTED_APP_VERSION,
  };
  const profileIds: string[] = [];
  const familyIds: string[] = [];

  beforeAll(async () => {
    process.env.JWT_SECRET = SECRET;
    process.env.MIN_SUPPORTED_APP_VERSION = clientHeaders["X-Client-Version"];
    const module = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    useRealtimeAdapter(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
    prisma = app.get(PrismaService);
  });

  afterAll(async () => {
    // Conversations and messages go with their family and profiles (CASCADE).
    await prisma?.family.deleteMany({ where: { id: { in: familyIds } } });
    await prisma?.profile.deleteMany({ where: { id: { in: profileIds } } });
    await app?.close();
    for (const [key, value] of Object.entries(previousEnv)) {
      if (value === undefined) delete process.env[key];
      else process.env[key] = value;
    }
  });

  /** A profile with a live session, and an access token for it. */
  async function user() {
    const id = crypto.randomUUID();
    profileIds.push(id);
    const profile = await prisma.profile.create({
      data: {
        id,
        email: `${id}@example.test`,
        display_name: "Chat e2e",
        password_hash: "fixture-only",
        auth_sessions: {
          create: { expires_at: new Date(Date.now() + 900_000) },
        },
      },
      include: { auth_sessions: true },
    });
    const token = await signer.signAsync(
      { sub: id, sid: profile.auth_sessions[0]!.id },
      { expiresIn: 300 }
    );
    return { id, token };
  }

  async function family(ownerId: string, memberIds: string[] = []) {
    const id = crypto.randomUUID();
    familyIds.push(id);
    await prisma.family.create({
      data: {
        id,
        name: "Chat e2e family",
        family_members: {
          create: [
            { user_id: ownerId, role: "OWNER" },
            ...memberIds.map((user_id) => ({
              user_id,
              role: "MEMBER" as const,
            })),
          ],
        },
      },
    });
    return id;
  }

  const call = (token: string, path: string, body?: unknown) =>
    fetch(`${url}/v1${path}`, {
      method: body === undefined ? "GET" : "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  const send = (token: string, conversationId: string, body: object) =>
    call(token, `/conversations/${conversationId}/messages`, body);

  const expectOutsider404 = async (response: Response) => {
    expect(response.status).toBe(404);
    expect(await response.json()).toEqual(NOT_FOUND);
  };

  /** Alice (owner) and Bob in one family, Mallory owning another. */
  async function chatRoom() {
    const [alice, bob, mallory] = await Promise.all([user(), user(), user()]);
    const familyId = await family(alice.id, [bob.id]);
    await family(mallory.id);
    const response = await call(
      alice.token,
      `/families/${familyId}/conversations/group`
    );
    const group = (await response.json()) as { id: string };
    return { alice, bob, mallory, familyId, group };
  }

  it("creates one group conversation per family, even on concurrent first access", async () => {
    const [alice, bob] = await Promise.all([user(), user()]);
    const familyId = await family(alice.id, [bob.id]);
    const tokens = [alice.token, bob.token];

    const responses = await Promise.all(
      [...tokens, ...tokens].map((token) =>
        call(token, `/families/${familyId}/conversations/group`)
      )
    );

    expect(responses.map((r) => r.status)).toEqual([200, 200, 200, 200]);
    const bodies = (await Promise.all(responses.map((r) => r.json()))) as {
      id: string;
    }[];
    expect(new Set(bodies.map((b) => b.id)).size).toBe(1);
    expect(bodies[0]).toMatchObject({ familyId, type: "GROUP" });
    expect(
      await prisma.conversation.count({ where: { family_id: familyId } })
    ).toBe(1);
  });

  it("stores a text message with the caller as sender", async () => {
    const { bob, group } = await chatRoom();
    const clientMessageId = crypto.randomUUID();

    const response = await send(bob.token, group.id, {
      clientMessageId,
      body: "Dinner at 7?",
    });

    expect(response.status).toBe(201);
    expect(await response.json()).toMatchObject({
      conversationId: group.id,
      senderId: bob.id,
      clientMessageId,
      type: "TEXT",
      body: "Dinner at 7?",
    });
  });

  it("stores one message for the same clientMessageId sent twice (T13)", async () => {
    const { alice, group } = await chatRoom();
    const message = { clientMessageId: crypto.randomUUID(), body: "Dinner?" };

    const first = await send(alice.token, group.id, message);
    const retry = await send(alice.token, group.id, message);

    expect([first.status, retry.status]).toEqual([201, 201]);
    expect(await retry.json()).toEqual(await first.json());
    expect(
      await prisma.message.count({ where: { conversation_id: group.id } })
    ).toBe(1);
  });

  it("accepts an upper-case conversation id and treats retries as one message", async () => {
    // ParseUUIDPipe accepts upper case; PostgreSQL returns lower case.
    const { bob, group } = await chatRoom();
    const message = { clientMessageId: crypto.randomUUID(), body: "Hi" };

    const first = await send(bob.token, group.id.toUpperCase(), message);
    const upperRetry = await send(bob.token, group.id.toUpperCase(), message);
    const lowerRetry = await send(bob.token, group.id, message);

    expect([first, upperRetry, lowerRetry].map((r) => r.status)).toEqual([
      201, 201, 201,
    ]);
    const stored = (await first.json()) as { id: string };
    expect(stored).toMatchObject({ conversationId: group.id });
    expect(await upperRetry.json()).toEqual(stored);
    expect(await lowerRetry.json()).toEqual(stored);
    expect(
      await prisma.message.count({ where: { conversation_id: group.id } })
    ).toBe(1);
  });

  it("stores one row when duplicates race (T13)", async () => {
    const { alice, group } = await chatRoom();
    const message = { clientMessageId: crypto.randomUUID(), body: "race" };

    const responses = await Promise.all(
      Array.from({ length: 5 }, () => send(alice.token, group.id, message))
    );

    expect(responses.map((r) => r.status)).toEqual([201, 201, 201, 201, 201]);
    const ids = new Set(
      (await Promise.all(responses.map((r) => r.json()))).map(
        (body) => (body as { id: string }).id
      )
    );
    expect(ids.size).toBe(1);
    expect(
      await prisma.message.count({ where: { conversation_id: group.id } })
    ).toBe(1);
  });

  it("answers 409 when a clientMessageId is reused with another body", async () => {
    const { alice, group } = await chatRoom();
    const clientMessageId = crypto.randomUUID();
    await send(alice.token, group.id, { clientMessageId, body: "one" });

    const reused = await send(alice.token, group.id, {
      clientMessageId,
      body: "two",
    });

    expect(reused.status).toBe(409);
    expect(await reused.json()).toMatchObject({
      code: "CLIENT_MESSAGE_ID_REUSED",
    });
    expect(
      await prisma.message.findMany({
        where: { conversation_id: group.id },
        select: { body: true },
      })
    ).toEqual([{ body: "one" }]);
  });

  it("answers 409 when a clientMessageId is reused in another conversation", async () => {
    // The key is (caller, clientMessageId) across all conversations, so a
    // second family's group must not get its own copy.
    const { alice, group } = await chatRoom();
    const otherFamilyId = await family(alice.id);
    const other = (await (
      await call(alice.token, `/families/${otherFamilyId}/conversations/group`)
    ).json()) as { id: string };
    const message = { clientMessageId: crypto.randomUUID(), body: "same" };
    expect((await send(alice.token, group.id, message)).status).toBe(201);

    const reused = await send(alice.token, other.id, message);

    expect(reused.status).toBe(409);
    expect(await reused.json()).toMatchObject({
      code: "CLIENT_MESSAGE_ID_REUSED",
    });
    expect(
      await prisma.message.count({
        where: {
          sender_id: alice.id,
          client_message_id: message.clientMessageId,
        },
      })
    ).toBe(1);
    expect(
      await prisma.message.count({ where: { conversation_id: other.id } })
    ).toBe(0);
  });

  it("ignores a forged sender and uses the caller from the token", async () => {
    const { alice, bob, group } = await chatRoom();

    const response = await send(bob.token, group.id, {
      clientMessageId: crypto.randomUUID(),
      body: "I am Alice",
      senderId: alice.id,
      sender_id: alice.id,
    });

    expect(response.status).toBe(201);
    expect(await response.json()).toMatchObject({ senderId: bob.id });
    expect(
      await prisma.message.findMany({
        where: { conversation_id: group.id },
        select: { sender_id: true },
      })
    ).toEqual([{ sender_id: bob.id }]);
  });

  it("hides every chat route from a user of another family", async () => {
    const { alice, mallory, familyId, group } = await chatRoom();
    await send(alice.token, group.id, {
      clientMessageId: crypto.randomUUID(),
      body: "family only",
    });

    await expectOutsider404(
      await call(mallory.token, `/families/${familyId}/conversations/group`)
    );
    await expectOutsider404(
      await send(mallory.token, group.id, {
        clientMessageId: crypto.randomUUID(),
        body: "let me in",
      })
    );
    await expectOutsider404(
      await call(mallory.token, `/conversations/${group.id}/messages`)
    );
    expect(
      await prisma.message.count({ where: { conversation_id: group.id } })
    ).toBe(1);
  });

  it("hides the chat from a member once their membership is inactive", async () => {
    const { bob, familyId, group } = await chatRoom();
    const groupPath = `/families/${familyId}/conversations/group`;
    expect((await call(bob.token, groupPath)).status).toBe(200);

    await prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: bob.id } },
      data: { status: "INACTIVE" },
    });

    await expectOutsider404(await call(bob.token, groupPath));
    await expectOutsider404(
      await send(bob.token, group.id, {
        clientMessageId: crypto.randomUUID(),
        body: "still here?",
      })
    );
    await expectOutsider404(
      await call(bob.token, `/conversations/${group.id}/messages`)
    );
  });

  it("pages history newest first and follows nextCursor to the end", async () => {
    const { alice, bob, group } = await chatRoom();
    for (let i = 1; i <= 5; i += 1) {
      await send(i % 2 ? alice.token : bob.token, group.id, {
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
        bob.token,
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
    await say(mine.alice.token, mine.group.id, "mine-old");
    for (const body of ["theirs-1", "theirs-2"]) {
      await say(theirs.alice.token, theirs.group.id, body);
    }
    await say(mine.alice.token, mine.group.id, "mine-new");
    // A structurally valid cursor pointing at a message of another family's
    // conversation (between mine-old and mine-new in time).
    const foreign = await call(
      theirs.alice.token,
      `/conversations/${theirs.group.id}/messages?limit=1`
    );
    const { nextCursor } = (await foreign.json()) as { nextCursor: string };

    const response = await call(
      mine.alice.token,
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
    const { alice, group } = await chatRoom();

    const response = await call(
      alice.token,
      `/conversations/${group.id}/messages?cursor=not-a-cursor`
    );

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({
      code: "VALIDATION_FAILED",
      message: "Invalid cursor",
    });
  });

  it("answers an unknown conversation exactly like a hidden one", async () => {
    const { alice } = await chatRoom();

    await expectOutsider404(
      await send(alice.token, crypto.randomUUID(), {
        clientMessageId: crypto.randomUUID(),
        body: "anyone?",
      })
    );
    await expectOutsider404(
      await call(alice.token, `/conversations/${crypto.randomUUID()}/messages`)
    );
  });

  it("requires a token on every chat route", async () => {
    const id = crypto.randomUUID();
    const responses = await Promise.all([
      fetch(`${url}/v1/families/${id}/conversations/group`, {
        headers: clientHeaders,
      }),
      fetch(`${url}/v1/conversations/${id}/messages`, {
        headers: clientHeaders,
      }),
      fetch(`${url}/v1/conversations/${id}/messages`, {
        method: "POST",
        headers: { ...clientHeaders, "Content-Type": "application/json" },
        body: JSON.stringify({ clientMessageId: id, body: "hi" }),
      }),
    ]);

    expect(responses.map((r) => r.status)).toEqual([401, 401, 401]);
  });
});
