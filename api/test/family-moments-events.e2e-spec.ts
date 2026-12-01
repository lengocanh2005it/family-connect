/**
 * Family and moments wired to the inbox (#43) and realtime hints (#28):
 * MEMBER_JOINED on invite claim, moment.created to the family room,
 * COMMENT_ADDED to the moment author, and inbox rows dropped when their
 * comment or moment is deleted. Real HTTP, real WebSockets, real PostgreSQL.
 */
import WebSocket from "ws";
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  uploadPhoto,
  type TestApp,
  type TestUser,
} from "./support/index.js";

type Frame = { event: string; data?: Record<string, string> };
type Row = {
  eventType: string;
  entityId: string;
  parentId: string | null;
  actorId: string | null;
};

/** Lets frames already on the wire arrive before asserting none did. */
const settle = () => new Promise((resolve) => setTimeout(resolve, 150));

describe("Family and moments events", () => {
  let api: TestApp;
  const sockets: WebSocket[] = [];

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterEach(() => {
    for (const ws of sockets.splice(0)) ws.close();
  });

  afterAll(async () => {
    await api?.close();
  });

  async function call(
    token: string,
    method: string,
    path: string,
    body?: unknown
  ) {
    return fetch(`${api.url}/v1${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  async function ok(response: Promise<Response>) {
    const res = await response;
    expect(res.status).toBeLessThan(300);
    return res.status === 204 ? {} : (res.json() as Promise<any>); // eslint-disable-line @typescript-eslint/no-explicit-any
  }

  /** The caller's live inbox rows, newest first. */
  async function inbox(token: string): Promise<Row[]> {
    const page = await ok(call(token, "GET", "/notifications"));
    return (
      page.items as {
        type: string;
        entityId: string;
        parentId: string | null;
        actorId: string | null;
      }[]
    ).map(({ type, entityId, parentId, actorId }) => ({
      eventType: type,
      entityId,
      parentId,
      actorId,
    }));
  }

  /** MEMBER_JOINED rows about `profileId` joining `familyId`. */
  function joins(rows: Row[], profileId: string, familyId: string) {
    return rows.filter(
      (r) =>
        r.eventType === "MEMBER_JOINED" &&
        r.actorId === profileId &&
        r.parentId === familyId
    );
  }

  /** Opens a socket and resolves once the server says its rooms are ready. */
  async function connect(token: string) {
    const ws = new WebSocket(`${api.url.replace("http", "ws")}/v1/realtime`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    sockets.push(ws);
    const frames: Frame[] = [];
    let arrived = () => {};
    ws.on("message", (raw) => {
      frames.push(JSON.parse(raw.toString()) as Frame);
      arrived();
    });
    const waitFor = async (match: (frame: Frame) => boolean) => {
      for (;;) {
        const found = frames.find(match);
        if (found) return found;
        await new Promise<void>((resolve) => (arrived = resolve));
      }
    };
    expect(await waitFor(() => true)).toEqual({ event: "ready" });
    return {
      nextHint: async (type: string) =>
        (await waitFor((frame) => frame.data?.type === type)).data,
      hints: (type: string) =>
        frames.filter((f) => f.event === "hint" && f.data?.type === type),
    };
  }

  async function invite(ownerToken: string, familyId: string) {
    const { token } = await ok(
      call(ownerToken, "POST", `/families/${familyId}/invites`, {})
    );
    return token as string;
  }

  describe("MEMBER_JOINED", () => {
    it("tells every active member except the joiner, once", async () => {
      const owner = await createUser(api.prisma, { displayName: "Owner" });
      const bob = await createUser(api.prisma, { displayName: "Bob" });
      const carol = await createUser(api.prisma, { displayName: "Carol" });
      const family = await createFamily(api.prisma, { owner, members: [bob] });
      const [ownerToken, bobToken, carolToken] = await Promise.all(
        [owner, bob, carol].map((u) => loginAs(api.url, u))
      );
      const ownerSocket = await connect(ownerToken);

      const token = await invite(ownerToken, family.id);
      await ok(call(carolToken, "POST", "/invites/claim", { token }));
      // A double tap is a replay: no new row.
      await ok(call(carolToken, "POST", "/invites/claim", { token }));

      // The entity is the membership (family-scoped); the joiner is the actor
      // and the family is the parent the app opens.
      const ownerRows = await inbox(ownerToken);
      expect(ownerRows).toEqual([
        {
          eventType: "MEMBER_JOINED",
          entityId: expect.any(String),
          parentId: family.id,
          actorId: carol.id,
        },
      ]);
      expect(ownerRows[0].entityId).not.toBe(carol.id);
      expect(await inbox(bobToken)).toEqual(ownerRows);
      expect(await inbox(carolToken)).toEqual([]);
      expect(await ownerSocket.nextHint("notification.created")).toEqual(
        expect.objectContaining({ type: "notification.created" })
      );
    });

    it("on a rejoin reaches only members who were never told", async () => {
      const owner = await createUser(api.prisma, { displayName: "Owner" });
      const carol = await createUser(api.prisma, { displayName: "Carol" });
      const dave = await createUser(api.prisma, { displayName: "Dave" });
      const family = await createFamily(api.prisma, { owner });
      const [ownerToken, carolToken, daveToken] = await Promise.all(
        [owner, carol, dave].map((u) => loginAs(api.url, u))
      );
      const claim = async (token: string) =>
        ok(
          call(token, "POST", "/invites/claim", {
            token: await invite(ownerToken, family.id),
          })
        );

      await claim(carolToken);
      await ok(call(carolToken, "POST", `/families/${family.id}/leave`));
      await claim(daveToken);
      await claim(carolToken);

      // Same family, same membership entity: the owner keeps one row.
      expect(joins(await inbox(ownerToken), carol.id, family.id)).toHaveLength(
        1
      );
      // Dave joined while Carol was away, so her rejoin is news to him.
      expect(joins(await inbox(daveToken), carol.id, family.id)).toHaveLength(
        1
      );
      expect(joins(await inbox(carolToken), carol.id, family.id)).toHaveLength(
        0
      );
    });

    it("notifies again when the same person joins a second shared family", async () => {
      // C is in F1 and F2; B is in F1 and then joins F2.
      const c = await createUser(api.prisma, { displayName: "C" });
      const b = await createUser(api.prisma, { displayName: "B" });
      const f1 = await createFamily(api.prisma, { owner: c });
      const f2 = await createFamily(api.prisma, { owner: c });
      const [cToken, bToken] = await Promise.all(
        [c, b].map((u) => loginAs(api.url, u))
      );
      for (const family of [f1, f2]) {
        await ok(
          call(bToken, "POST", "/invites/claim", {
            token: await invite(cToken, family.id),
          })
        );
      }

      const rows = await inbox(cToken);
      expect(joins(rows, b.id, f1.id)).toHaveLength(1);
      expect(joins(rows, b.id, f2.id)).toHaveLength(1);
      expect(new Set(rows.map((r) => r.entityId)).size).toBe(2);
    });
  });

  describe("moments", () => {
    let alice: TestUser;
    let bob: TestUser;
    let familyId: string;
    let aliceToken: string;
    let bobToken: string;
    let outsiderToken: string;

    beforeEach(async () => {
      alice = await createUser(api.prisma, { displayName: "Alice" });
      bob = await createUser(api.prisma, { displayName: "Bob" });
      const outsider = await createUser(api.prisma, { displayName: "Out" });
      ({ id: familyId } = await createFamily(api.prisma, {
        owner: alice,
        members: [bob],
      }));
      await createFamily(api.prisma, { owner: outsider });
      [aliceToken, bobToken, outsiderToken] = await Promise.all(
        [alice, bob, outsider].map((u) => loginAs(api.url, u))
      );
    });

    async function post(token: string, requestId = crypto.randomUUID()) {
      const uploaded = await uploadPhoto(api.url, token, familyId);
      const { id: mediaId } = (await uploaded.json()) as { id: string };
      const body = { requestId, mediaIds: [mediaId] };
      const moment = await ok(
        call(token, "POST", `/families/${familyId}/moments`, body)
      );
      return { moment: moment as { id: string }, body };
    }

    async function comment(
      token: string,
      momentId: string,
      requestId?: string
    ) {
      return (await ok(
        call(token, "POST", `/moments/${momentId}/comments`, {
          requestId: requestId ?? crypto.randomUUID(),
          body: "Synthetic comment",
        })
      )) as { id: string };
    }

    it("sends moment.created to the family room once, never outside", async () => {
      const bobSocket = await connect(bobToken);
      const outsiderSocket = await connect(outsiderToken);
      const { moment, body } = await post(aliceToken);

      expect(await bobSocket.nextHint("moment.created")).toEqual({
        type: "moment.created",
        familyId,
        momentId: moment.id,
        occurredAt: expect.any(String),
      });
      // A retry with the same requestId returns the moment and sends nothing.
      await ok(call(aliceToken, "POST", `/families/${familyId}/moments`, body));
      await settle();
      expect(bobSocket.hints("moment.created")).toHaveLength(1);
      expect(outsiderSocket.hints("moment.created")).toHaveLength(0);
    });

    it("tells the moment author about a comment, once, and not about their own", async () => {
      const { moment } = await post(aliceToken);
      const requestId = crypto.randomUUID();
      const bobs = await comment(bobToken, moment.id, requestId);
      await comment(bobToken, moment.id, requestId); // idempotent retry
      await comment(aliceToken, moment.id); // the author's own comment

      expect(await inbox(aliceToken)).toEqual([
        {
          eventType: "COMMENT_ADDED",
          entityId: bobs.id,
          parentId: moment.id,
          actorId: bob.id,
        },
      ]);
      // Only the author is a recipient: Bob hears nothing about Alice's reply.
      expect(await inbox(bobToken)).toEqual([]);
    });

    it("does not notify reactions (F19 has no reaction event)", async () => {
      const { moment } = await post(aliceToken);
      await ok(
        call(bobToken, "PUT", `/moments/${moment.id}/reaction`, {
          type: "LOVE",
        })
      );
      expect(await inbox(aliceToken)).toEqual([]);
    });

    it("drops the inbox row when its comment is deleted", async () => {
      const { moment } = await post(aliceToken);
      const bobs = await comment(bobToken, moment.id);
      expect(await inbox(aliceToken)).toHaveLength(1);
      await ok(
        call(bobToken, "DELETE", `/moments/${moment.id}/comments/${bobs.id}`)
      );
      expect(await inbox(aliceToken)).toEqual([]);
    });

    it("drops comment rows when their moment is deleted", async () => {
      const { moment } = await post(aliceToken);
      await comment(bobToken, moment.id);
      expect(await inbox(aliceToken)).toHaveLength(1);
      await ok(call(aliceToken, "DELETE", `/moments/${moment.id}`));
      expect(await inbox(aliceToken)).toEqual([]);
    });
  });
});
