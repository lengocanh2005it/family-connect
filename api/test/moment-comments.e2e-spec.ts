import { MomentsFixture, notFound } from "./moments-fixture.js";

// W2-T5 / T08 (comment part): comments on a moment with PostgreSQL.
type Comment = { id: string; body: string; authorId: string };
type Page = { items: Comment[]; nextCursor: string | null };

describe("Moments: comments (W2-T5) with PostgreSQL", () => {
  const f = new MomentsFixture();

  beforeAll(() => f.start());
  afterAll(() => f.stop());
  beforeEach(() => f.seed());
  afterEach(() => f.clean());

  const comments = (momentId: string) => `/moments/${momentId}/comments`;
  const send = (
    momentId: string,
    as: string,
    body: string,
    requestId?: string
  ) =>
    f.call("POST", comments(momentId), as, {
      requestId: requestId ?? crypto.randomUUID(),
      body,
    });

  it("T08: Alice posts, Bob comments, Alice reads the right comment on the right post", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const moment = await f.post(aliceId, familyId, {
      place: { label: "Da Lat" },
    });
    const other = await f.post(aliceId, familyId);

    const res = await send(moment.id, bobId, "  Beautiful!  ");
    expect(res.status).toBe(201);
    await send(other.id, bobId, "Elsewhere");

    const page = (await (
      await f.call("GET", comments(moment.id), aliceId)
    ).json()) as Page;
    expect(page.items).toEqual([
      expect.objectContaining({
        momentId: moment.id,
        authorId: bobId,
        body: "Beautiful!",
      }),
    ]);
    expect(page.nextCursor).toBeNull();
  });

  it("adds one comment for concurrent sends with the same requestId", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const moment = await f.post(aliceId, familyId);
    const requestId = crypto.randomUUID();

    const responses = await Promise.all([
      send(moment.id, bobId, "Once", requestId),
      send(moment.id, bobId, "Once", requestId),
      send(moment.id, bobId, "Once", requestId),
    ]);

    expect(responses.map((r) => r.status).sort()).toEqual([200, 200, 201]);
    expect(
      await f.prisma.momentComment.count({ where: { moment_id: moment.id } })
    ).toBe(1);
    const reused = await send(moment.id, bobId, "Different", requestId);
    expect(reused.status).toBe(409);
  });

  it("returns 404 to an outsider on every comment route", async () => {
    const { familyId, aliceId, bobId, outsiderId } = f.ids;
    const moment = await f.post(aliceId, familyId);
    const comment = (await (
      await send(moment.id, bobId, "Hi")
    ).json()) as Comment;
    const one = `${comments(moment.id)}/${comment.id}`;

    const attempts = [
      f.call("GET", comments(moment.id), outsiderId),
      send(moment.id, outsiderId, "Let me in"),
      f.call("PATCH", one, outsiderId, { body: "Mine" }),
      f.call("DELETE", one, outsiderId),
    ];
    for (const res of await Promise.all(attempts)) {
      expect(res.status).toBe(404);
      expect(await res.json()).toEqual(notFound);
    }
    const stored = await f.prisma.momentComment.findMany({
      where: { moment_id: moment.id },
    });
    expect(stored).toEqual([
      expect.objectContaining({ body: "Hi", deleted_at: null }),
    ]);
  });

  it("lets only the author edit and delete their comment", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const moment = await f.post(aliceId, familyId);
    const comment = (await (
      await send(moment.id, bobId, "Hi")
    ).json()) as Comment;
    const one = `${comments(moment.id)}/${comment.id}`;

    expect((await f.call("PATCH", one, aliceId, { body: "x" })).status).toBe(
      403
    );
    expect((await f.call("DELETE", one, aliceId)).status).toBe(403);
    const edited = await f.call("PATCH", one, bobId, { body: "Hello" });
    expect(edited.status).toBe(200);
    expect((await edited.json()).body).toBe("Hello");
    expect((await f.call("DELETE", one, bobId)).status).toBe(204);

    const page = (await (
      await f.call("GET", comments(moment.id), aliceId)
    ).json()) as Page;
    expect(page.items).toEqual([]);
    expect((await f.call("DELETE", one, bobId)).status).toBe(404);
  });

  it("closes comments when the moment is deleted or the member left", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const moment = await f.post(aliceId, familyId);
    await send(moment.id, bobId, "Hi");

    await f.leave(familyId, bobId);
    expect((await f.call("GET", comments(moment.id), bobId)).status).toBe(404);

    await f.call("DELETE", `/moments/${moment.id}`, aliceId);
    expect((await f.call("GET", comments(moment.id), aliceId)).status).toBe(
      404
    );
    expect((await send(moment.id, aliceId, "Late")).status).toBe(404);
  });

  it.each([
    ["a blank body", { requestId: crypto.randomUUID(), body: "   " }],
    ["a missing requestId", { body: "Hi" }],
    [
      "a body over 1000 characters",
      { requestId: crypto.randomUUID(), body: "x".repeat(1001) },
    ],
  ])("returns 400 for %s", async (_name, body) => {
    const { familyId, aliceId } = f.ids;
    const moment = await f.post(aliceId, familyId);

    const res = await f.call("POST", comments(moment.id), aliceId, body);

    expect(res.status).toBe(400);
  });
});
