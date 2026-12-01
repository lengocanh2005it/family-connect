import { MomentsFixture, notFound } from "./moments-fixture.js";

// W2-T4 / W2-T6 / W2-T7 API: the feed, one moment, edit and soft delete.
type Page = { items: { id: string }[]; nextCursor: string | null };

describe("Moments: feed, edit, delete with PostgreSQL", () => {
  const f = new MomentsFixture();

  beforeAll(() => f.start());
  afterAll(() => f.stop());
  beforeEach(() => f.seed());
  afterEach(() => f.clean());

  const feed = (as: string, query = "") =>
    f.call("GET", `/families/${f.ids.familyId}/moments${query}`, as);

  it("pages the feed newest first without gaps or repeats", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const posted: string[] = [];
    for (let n = 0; n < 5; n++)
      posted.push((await f.post(aliceId, familyId)).id);

    const seen: string[] = [];
    let cursor: string | null = null;
    do {
      const query: string = `?limit=2${cursor ? `&cursor=${cursor}` : ""}`;
      const res = await feed(bobId, query);
      expect(res.status).toBe(200);
      const page = (await res.json()) as Page;
      seen.push(...page.items.map((m) => m.id));
      cursor = page.nextCursor;
    } while (cursor);

    expect(seen).toEqual(posted.reverse());
  });

  it("never shows another family's moments or photos to an outsider", async () => {
    const { familyId, aliceId, outsiderId, otherFamilyId } = f.ids;
    const moment = await f.post(aliceId, familyId);
    await f.post(outsiderId, otherFamilyId);

    for (const path of [
      `/families/${familyId}/moments`,
      `/moments/${moment.id}`,
      `/media/${moment.mediaIds[0]}`,
    ]) {
      const res = await f.call("GET", path, outsiderId);
      expect(res.status).toBe(404);
      expect(await res.json()).toEqual(notFound);
    }
    // The outsider's own feed holds only their family's post.
    const own = await f.call(
      "GET",
      `/families/${otherFamilyId}/moments`,
      outsiderId
    );
    const page = (await own.json()) as Page;
    expect(page.items.map((m) => m.id)).not.toContain(moment.id);
  });

  it("closes the feed to a member who left", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    await f.post(aliceId, familyId);
    await f.leave(familyId, bobId);

    expect((await feed(bobId)).status).toBe(404);
  });

  it("lets only the author edit; an outsider gets 404", async () => {
    const { familyId, aliceId, bobId, outsiderId } = f.ids;
    const moment = await f.post(aliceId, familyId, {
      place: { label: "Home", lat: 10.7, lon: 106.6 },
    });
    const path = `/moments/${moment.id}`;

    const edited = await f.call("PATCH", path, aliceId, {
      caption: "Edited",
      place: null,
    });
    expect(edited.status).toBe(200);
    expect(await edited.json()).toMatchObject({
      caption: "Edited",
      place: null,
    });
    expect((await f.call("PATCH", path, bobId, { caption: "x" })).status).toBe(
      403
    );
    const outsider = await f.call("PATCH", path, outsiderId, { caption: "x" });
    expect(outsider.status).toBe(404);
    expect(await outsider.json()).toEqual(notFound);
  });

  it("soft-deletes: gone from the feed, the detail, the photo and a retry", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const mediaId = await f.upload(aliceId, familyId);
    const body = { requestId: crypto.randomUUID(), mediaIds: [mediaId] };
    const created = await f.call(
      "POST",
      `/families/${familyId}/moments`,
      aliceId,
      body
    );
    const { id } = await created.json();

    expect((await f.call("DELETE", `/moments/${id}`, bobId)).status).toBe(403);
    expect((await f.call("DELETE", `/moments/${id}`, aliceId)).status).toBe(
      204
    );

    expect(((await (await feed(bobId)).json()) as Page).items).toEqual([]);
    expect((await f.call("GET", `/moments/${id}`, bobId)).status).toBe(404);
    expect((await f.call("GET", `/media/${mediaId}`, bobId)).status).toBe(404);
    expect((await f.call("GET", `/media/${mediaId}`, aliceId)).status).toBe(
      404
    );
    expect((await f.call("DELETE", `/moments/${id}`, aliceId)).status).toBe(
      404
    );
    const retry = await f.call(
      "POST",
      `/families/${familyId}/moments`,
      aliceId,
      body
    );
    expect(retry.status).toBe(404);
    expect(await f.prisma.moment.count({ where: { id } })).toBe(1);
  });

  it.each([
    ["a malformed cursor", "?cursor=garbage"],
    ["a limit over 50", "?limit=51"],
  ])("returns 400 for %s", async (_name, query) => {
    expect((await feed(f.ids.bobId, query)).status).toBe(400);
  });
});
