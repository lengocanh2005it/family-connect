import sharp from "sharp";
import { MomentsFixture, notFound } from "./moments-fixture.js";

// W2-T4 / W2-T6 (post part of T08): posting a moment, its photo access, and
// requestId idempotency. Synthetic coordinates only.
const GPS_EXIF = {
  IFD0: { Make: "TestCam" },
  IFD3: {
    GPSLatitudeRef: "N",
    GPSLatitude: "10/1 46/1 0/1",
    GPSLongitudeRef: "E",
    GPSLongitude: "106/1 41/1 0/1",
  },
};

describe("Moments: post (W2-T4) with PostgreSQL", () => {
  const f = new MomentsFixture();

  beforeAll(() => f.start());
  afterAll(() => f.stop());
  beforeEach(() => f.seed());
  afterEach(() => f.clean());

  const postTo = (familyId: string, as: string, body: unknown) =>
    f.call("POST", `/families/${familyId}/moments`, as, body);

  it("T08: Alice posts a GPS-tagged photo with a place; Bob reads it without EXIF", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const original = await sharp({
      create: { width: 12, height: 8, channels: 3, background: "#88aa44" },
    })
      .jpeg()
      .withExif(GPS_EXIF)
      .toBuffer();
    const mediaId = await f.upload(aliceId, familyId, original);

    const res = await postTo(familyId, aliceId, {
      requestId: crypto.randomUUID(),
      mediaIds: [mediaId],
      caption: "Breakfast in Da Lat",
      place: { label: "Da Lat", lat: 11.94, lon: 108.44 },
      momentAt: "2026-11-30T08:00:00.000Z",
    });

    expect(res.status).toBe(201);
    const body = await res.json();
    expect(body).toEqual({
      id: expect.any(String),
      familyId,
      authorId: aliceId,
      caption: "Breakfast in Da Lat",
      place: { label: "Da Lat", lat: 11.94, lon: 108.44 },
      mediaIds: [mediaId],
      momentAt: "2026-11-30T08:00:00.000Z",
      createdAt: expect.any(String),
      updatedAt: expect.any(String),
      reactions: {
        counts: { LIKE: 0, LOVE: 0, HAHA: 0, WOW: 0, SAD: 0 },
        myReaction: null,
      },
    });
    const photo = await f.call("GET", `/media/${mediaId}`, bobId);
    expect(photo.status).toBe(200);
    const meta = await sharp(Buffer.from(await photo.arrayBuffer())).metadata();
    expect(meta.exif).toBeUndefined();
  });

  it("creates one moment for concurrent posts with the same requestId", async () => {
    const { familyId, aliceId } = f.ids;
    const mediaId = await f.upload(aliceId, familyId);
    const body = { requestId: crypto.randomUUID(), mediaIds: [mediaId] };

    const responses = await Promise.all([
      postTo(familyId, aliceId, body),
      postTo(familyId, aliceId, body),
      postTo(familyId, aliceId, body),
    ]);

    expect(responses.map((r) => r.status).sort()).toEqual([200, 200, 201]);
    const ids = await Promise.all(
      responses.map(async (r) => (await r.json()).id)
    );
    expect(new Set(ids).size).toBe(1);
    expect(
      await f.prisma.moment.count({ where: { family_id: familyId } })
    ).toBe(1);
  });

  it("returns 404 to an outsider posting, and for a photo that is not the caller's", async () => {
    const { familyId, aliceId, bobId, outsiderId, otherFamilyId } = f.ids;
    const alicePhoto = await f.upload(aliceId, familyId);
    const outsiderPhoto = await f.upload(outsiderId, otherFamilyId);

    const cases = [
      [outsiderId, [outsiderPhoto]],
      [bobId, [alicePhoto]],
      [aliceId, [outsiderPhoto]],
    ] as const;
    for (const [as, mediaIds] of cases) {
      const res = await postTo(familyId, as, {
        requestId: crypto.randomUUID(),
        mediaIds,
      });
      expect(res.status).toBe(404);
      expect(await res.json()).toEqual(notFound);
    }
    expect(
      await f.prisma.moment.count({ where: { family_id: familyId } })
    ).toBe(0);
  });

  it("keeps a moment's photo from outsiders and from members who left", async () => {
    const { familyId, aliceId, bobId, outsiderId } = f.ids;
    const moment = await f.post(aliceId, familyId);
    const path = `/media/${moment.mediaIds[0]}`;

    expect((await f.call("GET", path, bobId)).status).toBe(200);
    const outsider = await f.call("GET", path, outsiderId);
    expect(outsider.status).toBe(404);
    expect(await outsider.json()).toEqual(notFound);

    await f.leave(familyId, bobId);
    expect((await f.call("GET", path, bobId)).status).toBe(404);
  });

  it("rejects a photo already on another moment, and a reused requestId", async () => {
    const { familyId, aliceId } = f.ids;
    const first = await f.post(aliceId, familyId);
    const again = await postTo(familyId, aliceId, {
      requestId: crypto.randomUUID(),
      mediaIds: first.mediaIds,
    });
    expect(again.status).toBe(409);
    expect((await again.json()).code).toBe("MEDIA_ALREADY_ATTACHED");

    const requestId = crypto.randomUUID();
    const photo = await f.upload(aliceId, familyId);
    await postTo(familyId, aliceId, { requestId, mediaIds: [photo] });
    const other = await f.upload(aliceId, familyId);
    const reused = await postTo(familyId, aliceId, {
      requestId,
      mediaIds: [other],
    });
    expect(reused.status).toBe(409);
    expect((await reused.json()).code).toBe("REQUEST_ID_CONFLICT");
  });

  it.each([
    ["half a point", { place: { label: "Home", lat: 10 } }],
    ["no photo", { mediaIds: [] }],
    ["a time in the future", { momentAt: "2099-01-01T00:00:00Z" }],
    ["a non-UUID requestId", { requestId: "tap-1" }],
  ])("returns 400 for %s", async (_name, overrides) => {
    const { familyId, aliceId } = f.ids;
    const mediaId = await f.upload(aliceId, familyId);

    const res = await postTo(familyId, aliceId, {
      requestId: crypto.randomUUID(),
      mediaIds: [mediaId],
      ...overrides,
    });

    expect(res.status).toBe(400);
  });

  it("requires a token", async () => {
    const res = await postTo(f.ids.familyId, undefined as never, {});
    expect(res.status).toBe(401);
  });
});
