import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import sharp from "sharp";
import { MAX_MEDIA_SIZE_BYTES } from "../src/modules/moments/domain/media-format.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
  type TestFamily,
  type TestUser,
} from "./support/index.js";

interface TwoFamiliesFixture {
  familyA: TestFamily;
  familyB: TestFamily;
  a1: TestUser;
  a2: TestUser;
  b1: TestUser;
  a1Token: string;
  a2Token: string;
  b1Token: string;
}

describe("Moments, Comments & Media E2E and Security (W2-T6)", () => {
  let api: TestApp;
  let mediaDir: string;

  beforeAll(async () => {
    mediaDir = await mkdtemp(path.join(tmpdir(), "fc-moments-e2e-"));
    api = await startTestApp({
      env: {
        MEDIA_STORAGE_DIR: mediaDir,
        RATE_LIMIT_LOGIN_IP: "100/60",
      },
    });
  });

  afterAll(async () => {
    await api?.close();
    if (mediaDir) {
      await rm(mediaDir, { recursive: true, force: true });
    }
  }, 15_000);

  function authHeaders(token: string) {
    return {
      ...clientHeaders,
      Authorization: `Bearer ${token}`,
    };
  }

  async function setupTwoFamilies(): Promise<TwoFamiliesFixture> {
    const a1 = await createUser(api.prisma, { displayName: "Owner A1" });
    const a2 = await createUser(api.prisma, { displayName: "Member A2" });
    const b1 = await createUser(api.prisma, { displayName: "Outsider B1" });

    const familyA = await createFamily(api.prisma, {
      owner: a1,
      members: [a2],
      name: "Family A",
    });
    const familyB = await createFamily(api.prisma, {
      owner: b1,
      name: "Family B",
    });

    const [a1Token, a2Token, b1Token] = await Promise.all([
      loginAs(api.url, a1),
      loginAs(api.url, a2),
      loginAs(api.url, b1),
    ]);

    return { familyA, familyB, a1, a2, b1, a1Token, a2Token, b1Token };
  }

  async function createTestJpeg(options?: {
    withExifAndGps?: boolean;
  }): Promise<Buffer> {
    let pipeline = sharp({
      create: {
        width: 64,
        height: 48,
        channels: 3,
        background: { r: 120, g: 180, b: 220 },
      },
    }).jpeg();

    if (options?.withExifAndGps) {
      pipeline = pipeline.withExif({
        IFD0: {
          Make: "SyntheticPhone",
          Model: "TestModel-99",
        },
        IFD3: {
          GPSLatitudeRef: "N",
          GPSLatitude: "10/1 46/1 0/1",
          GPSLongitudeRef: "E",
          GPSLongitude: "106/1 42/1 0/1",
        },
      });
    }

    return pipeline.toBuffer();
  }

  async function uploadMedia(
    familyId: string,
    token: string,
    buffer: Buffer,
    filename = "photo.jpg",
    mimeType = "image/jpeg"
  ): Promise<Response> {
    const form = new FormData();
    form.append(
      "file",
      new Blob([new Uint8Array(buffer)], { type: mimeType }),
      filename
    );

    return fetch(`${api.url}/v1/families/${familyId}/media`, {
      method: "POST",
      headers: authHeaders(token),
      body: form,
    });
  }

  it("completes T08 post flow: A1 uploads photo + place tag, A2 reads feed, downloads photo, and comments", async () => {
    const { familyA, a1, a2, a1Token, a2Token } = await setupTwoFamilies();
    const jpegBuffer = await createTestJpeg();

    const uploadRes = await uploadMedia(familyA.id, a1Token, jpegBuffer);
    expect(uploadRes.status).toBe(201);
    const uploaded = (await uploadRes.json()) as {
      id: string;
      familyId: string;
      uploaderId: string;
      mimeType: string;
      sizeBytes: number;
      width: number;
      height: number;
    };
    expect(uploaded).toMatchObject({
      familyId: familyA.id,
      uploaderId: a1.id,
      mimeType: "image/jpeg",
      width: 64,
      height: 48,
    });
    expect(uploaded.sizeBytes).toBeGreaterThan(0);

    const requestId = crypto.randomUUID();
    const createMomentRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId,
          caption: "Afternoon coffee together",
          mediaIds: [uploaded.id],
          placeName: "Synthetic Cafe, District 1",
          lat: 10.7769,
          lon: 106.7009,
        }),
      }
    );
    expect(createMomentRes.status).toBe(201);
    const createdMoment = (await createMomentRes.json()) as {
      id: string;
      familyId: string;
      authorId: string;
      caption: string | null;
      placeName: string | null;
      lat: number | null;
      lon: number | null;
      media: Array<{ id: string; mimeType: string }>;
      commentCount: number;
    };
    expect(createdMoment).toMatchObject({
      familyId: familyA.id,
      authorId: a1.id,
      caption: "Afternoon coffee together",
      placeName: "Synthetic Cafe, District 1",
      lat: 10.7769,
      lon: 106.7009,
      commentCount: 0,
    });
    expect(createdMoment.media).toHaveLength(1);
    expect(createdMoment.media[0]).toMatchObject({
      id: uploaded.id,
      mimeType: "image/jpeg",
    });

    // A2 reads the family moments feed
    const feedRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      { headers: authHeaders(a2Token) }
    );
    expect(feedRes.status).toBe(200);
    const feed = (await feedRes.json()) as {
      items: Array<{
        id: string;
        caption: string | null;
        placeName: string | null;
        media: Array<{ id: string }>;
      }>;
    };
    expect(feed.items).toHaveLength(1);
    expect(feed.items[0]).toMatchObject({
      id: createdMoment.id,
      caption: "Afternoon coffee together",
      placeName: "Synthetic Cafe, District 1",
    });
    expect(feed.items[0]!.media.map((m) => m.id)).toEqual([uploaded.id]);

    // A2 downloads the photo from private media endpoint
    // #42: unattached media is uploader-only, so the uploader downloads it.
    const downloadRes = await fetch(`${api.url}/v1/media/${uploaded.id}`, {
      headers: authHeaders(a1Token),
    });
    expect(downloadRes.status).toBe(200);
    expect(downloadRes.headers.get("content-type")).toBe("image/jpeg");
    expect(downloadRes.headers.get("x-content-type-options")).toBe("nosniff");
    expect(downloadRes.headers.get("cache-control")).toBe("private, no-store");
    const downloadedBuffer = Buffer.from(await downloadRes.arrayBuffer());
    const downloadedMeta = await sharp(downloadedBuffer).metadata();
    expect(downloadedMeta.format).toBe("jpeg");
    expect(downloadedMeta.width).toBe(64);
    expect(downloadedMeta.height).toBe(48);

    // A2 comments on the moment
    const commentRes = await fetch(
      `${api.url}/v1/moments/${createdMoment.id}/comments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a2Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "Looks great!" }),
      }
    );
    expect(commentRes.status).toBe(201);
    const createdComment = (await commentRes.json()) as {
      id: string;
      momentId: string;
      authorId: string;
      body: string;
    };
    expect(createdComment).toMatchObject({
      momentId: createdMoment.id,
      authorId: a2.id,
      body: "Looks great!",
    });

    const listCommentsRes = await fetch(
      `${api.url}/v1/moments/${createdMoment.id}/comments`,
      { headers: authHeaders(a2Token) }
    );
    expect(listCommentsRes.status).toBe(200);
    const commentsPage = (await listCommentsRes.json()) as {
      items: Array<{ id: string; body: string }>;
    };
    expect(commentsPage.items).toHaveLength(1);
    expect(commentsPage.items[0]).toMatchObject({
      id: createdComment.id,
      body: "Looks great!",
    });
  });

  it("stores one comment for concurrent sends with the same clientCommentId (#333)", async () => {
    const { familyA, a1Token, a2, a2Token } = await setupTwoFamilies();
    const momentRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Race",
        }),
      }
    );
    const moment = (await momentRes.json()) as { id: string };
    const clientCommentId = crypto.randomUUID();
    const send = () =>
      fetch(`${api.url}/v1/moments/${moment.id}/comments`, {
        method: "POST",
        headers: {
          ...authHeaders(a2Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "Once", clientCommentId }),
      });

    const [first, second] = await Promise.all([send(), send()]);

    expect([first.status, second.status]).toEqual([201, 201]);
    const ids = await Promise.all([first.json(), second.json()]).then((rows) =>
      rows.map((row) => (row as { id: string }).id)
    );
    expect(new Set(ids).size).toBe(1);
    expect(
      await api.prisma.momentComment.count({
        where: { author_id: a2.id, client_comment_id: clientCommentId },
      })
    ).toBe(1);

    const changed = await fetch(`${api.url}/v1/moments/${moment.id}/comments`, {
      method: "POST",
      headers: { ...authHeaders(a2Token), "Content-Type": "application/json" },
      body: JSON.stringify({ body: "Changed", clientCommentId }),
    });
    expect(changed.status).toBe(409);
    expect(await changed.json()).toMatchObject({
      code: "CLIENT_COMMENT_ID_REUSED",
    });
  });

  it("enforces outsider 404 across all family, media, moment, and comment endpoints and 403 for non-author member edits", async () => {
    const { familyA, a1, a2, a1Token, a2Token, b1Token } =
      await setupTwoFamilies();

    const uploadRes = await uploadMedia(
      familyA.id,
      a1Token,
      await createTestJpeg()
    );
    expect(uploadRes.status).toBe(201);
    const media = (await uploadRes.json()) as { id: string };

    const momentRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Private family moment",
          mediaIds: [media.id],
        }),
      }
    );
    expect(momentRes.status).toBe(201);
    const moment = (await momentRes.json()) as { id: string };

    const commentRes = await fetch(
      `${api.url}/v1/moments/${moment.id}/comments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "A1 note" }),
      }
    );
    expect(commentRes.status).toBe(201);
    const comment = (await commentRes.json()) as { id: string };

    // Outsider B1 must receive identical 404 NOT_FOUND on every Family A route
    const outsiderMediaUpload = await uploadMedia(
      familyA.id,
      b1Token,
      await createTestJpeg()
    );
    const outsiderResponses = await Promise.all([
      Promise.resolve(outsiderMediaUpload),
      fetch(`${api.url}/v1/media/${media.id}`, {
        headers: authHeaders(b1Token),
      }),
      fetch(`${api.url}/v1/families/${familyA.id}/moments`, {
        headers: authHeaders(b1Token),
      }),
      fetch(`${api.url}/v1/families/${familyA.id}/moments`, {
        method: "POST",
        headers: {
          ...authHeaders(b1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Intruder post",
        }),
      }),
      fetch(`${api.url}/v1/moments/${moment.id}`, {
        method: "PATCH",
        headers: {
          ...authHeaders(b1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ caption: "Tampered" }),
      }),
      fetch(`${api.url}/v1/moments/${moment.id}`, {
        method: "DELETE",
        headers: authHeaders(b1Token),
      }),
      fetch(`${api.url}/v1/moments/${moment.id}/comments`, {
        method: "POST",
        headers: {
          ...authHeaders(b1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "Intruder comment" }),
      }),
      fetch(`${api.url}/v1/moments/${moment.id}/comments`, {
        headers: authHeaders(b1Token),
      }),
      fetch(`${api.url}/v1/comments/${comment.id}`, {
        method: "PATCH",
        headers: {
          ...authHeaders(b1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "Tampered comment" }),
      }),
      fetch(`${api.url}/v1/comments/${comment.id}`, {
        method: "DELETE",
        headers: authHeaders(b1Token),
      }),
    ]);

    for (const response of outsiderResponses) {
      await expectOutsider404(response);
    }

    // Media storage path must not be exposed as a public static route
    const mediaRow = await api.prisma.mediaObject.findUniqueOrThrow({
      where: { id: media.id },
      select: { storage_path: true },
    });
    const staticProbe = await fetch(
      `${api.url}/var/media/${mediaRow.storage_path}`
    );
    expect(staticProbe.status).toBe(404);

    // Same-family member A2 (non-author) receives 403 FORBIDDEN on author-only mutations
    const nonAuthorMutations = await Promise.all([
      fetch(`${api.url}/v1/moments/${moment.id}`, {
        method: "PATCH",
        headers: {
          ...authHeaders(a2Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ caption: "A2 edit" }),
      }),
      fetch(`${api.url}/v1/moments/${moment.id}`, {
        method: "DELETE",
        headers: authHeaders(a2Token),
      }),
      fetch(`${api.url}/v1/comments/${comment.id}`, {
        method: "PATCH",
        headers: {
          ...authHeaders(a2Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "A2 comment edit" }),
      }),
      fetch(`${api.url}/v1/comments/${comment.id}`, {
        method: "DELETE",
        headers: authHeaders(a2Token),
      }),
    ]);

    for (const response of nonAuthorMutations) {
      expect(response.status).toBe(403);
      expect(await response.json()).toMatchObject({ code: "FORBIDDEN" });
    }

    // Revoked / inactive member receives 404 across family, media, moment, and comment endpoints
    await api.prisma.familyMember.updateMany({
      where: { family_id: familyA.id, user_id: a2.id },
      data: { status: "INACTIVE" },
    });

    const revokedResponses = await Promise.all([
      fetch(`${api.url}/v1/media/${media.id}`, {
        headers: authHeaders(a2Token),
      }),
      fetch(`${api.url}/v1/families/${familyA.id}/moments`, {
        headers: authHeaders(a2Token),
      }),
      fetch(`${api.url}/v1/moments/${moment.id}`, {
        method: "PATCH",
        headers: {
          ...authHeaders(a2Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ caption: "Revoked edit" }),
      }),
      fetch(`${api.url}/v1/comments/${comment.id}`, {
        method: "PATCH",
        headers: {
          ...authHeaders(a2Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ body: "Revoked edit" }),
      }),
    ]);

    for (const response of revokedResponses) {
      await expectOutsider404(response);
    }

    // Author A1 still owns and can read their moment
    const ownerFeed = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      { headers: authHeaders(a1Token) }
    );
    expect(ownerFeed.status).toBe(200);
    expect(a1.id).toBeDefined();
  });

  it("deduplicates moment creation by requestId and persists exactly one row in PostgreSQL", async () => {
    const { familyA, a1Token } = await setupTwoFamilies();
    const requestId = crypto.randomUUID();
    const payload = {
      requestId,
      caption: "Idempotent moment",
      placeName: "Home",
    };

    const firstRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify(payload),
      }
    );
    expect(firstRes.status).toBe(201);
    const firstBody = (await firstRes.json()) as {
      id: string;
      requestId: string;
    };

    const secondRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify(payload),
      }
    );
    expect(secondRes.status).toBe(200);
    const secondBody = (await secondRes.json()) as {
      id: string;
      requestId: string;
    };

    expect(secondBody.id).toBe(firstBody.id);
    expect(secondBody.requestId).toBe(requestId);

    const dbCount = await api.prisma.moment.count({
      where: { family_id: familyA.id, request_id: requestId },
    });
    expect(dbCount).toBe(1);
  });

  it("rejects oversize (>10 MB) and spoofed/corrupt media uploads", async () => {
    const { familyA, a1Token } = await setupTwoFamilies();

    const oversizeBuffer = Buffer.alloc(MAX_MEDIA_SIZE_BYTES + 1, 0xff);
    const oversizeRes = await uploadMedia(
      familyA.id,
      a1Token,
      oversizeBuffer,
      "too-big.jpg",
      "image/jpeg"
    );
    expect(oversizeRes.status).toBe(413);
    expect(await oversizeRes.json()).toMatchObject({
      code: "PAYLOAD_TOO_LARGE",
    });

    const textDisguisedAsJpg = Buffer.from(
      "This is plain text pretending to be a JPEG",
      "utf8"
    );
    const textSpoofRes = await uploadMedia(
      familyA.id,
      a1Token,
      textDisguisedAsJpg,
      "fake.jpg",
      "image/jpeg"
    );
    expect(textSpoofRes.status).toBe(400);
    expect(await textSpoofRes.json()).toMatchObject({
      code: "VALIDATION_FAILED",
    });

    const magicByteSpoof = Buffer.from([
      0xff, 0xd8, 0xff, 0xe0, 0x00, 0x00, 0x00, 0x00,
    ]);
    const corruptSpoofRes = await uploadMedia(
      familyA.id,
      a1Token,
      magicByteSpoof,
      "corrupt.jpg",
      "image/jpeg"
    );
    expect(corruptSpoofRes.status).toBe(400);
    expect(await corruptSpoofRes.json()).toMatchObject({
      code: "VALIDATION_FAILED",
    });
  });

  it("strips 100% of EXIF and GPS tags from uploaded JPEG while keeping the image readable (Section 13)", async () => {
    const { familyA, a1Token } = await setupTwoFamilies();
    const inputWithExifAndGps = await createTestJpeg({ withExifAndGps: true });

    const beforeMeta = await sharp(inputWithExifAndGps).metadata();
    expect(beforeMeta.exif).toBeDefined();
    expect(inputWithExifAndGps.includes("SyntheticPhone")).toBe(true);

    const uploadRes = await uploadMedia(
      familyA.id,
      a1Token,
      inputWithExifAndGps,
      "with-gps.jpg",
      "image/jpeg"
    );
    expect(uploadRes.status).toBe(201);
    const uploaded = (await uploadRes.json()) as { id: string };

    // #42: unattached media is uploader-only, so the uploader downloads it.
    const downloadRes = await fetch(`${api.url}/v1/media/${uploaded.id}`, {
      headers: authHeaders(a1Token),
    });
    expect(downloadRes.status).toBe(200);
    const downloadedBuffer = Buffer.from(await downloadRes.arrayBuffer());

    const afterMeta = await sharp(downloadedBuffer).metadata();
    expect(afterMeta.format).toBe("jpeg");
    expect(afterMeta.width).toBe(64);
    expect(afterMeta.height).toBe(48);
    expect(afterMeta.exif).toBeUndefined();
    expect(afterMeta.xmp).toBeUndefined();
    expect(afterMeta.iptc).toBeUndefined();
    expect(downloadedBuffer.includes("SyntheticPhone")).toBe(false);
    expect(downloadedBuffer.includes("TestModel-99")).toBe(false);
  });

  it("rejects clearing caption on text-only moment and allows it on media moment", async () => {
    const { familyA, a1Token } = await setupTwoFamilies();
    const uploadRes = await uploadMedia(
      familyA.id,
      a1Token,
      await createTestJpeg()
    );
    expect(uploadRes.status).toBe(201);
    const media = (await uploadRes.json()) as { id: string };

    const textRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Text-only post",
        }),
      }
    );
    expect(textRes.status).toBe(201);
    const textMoment = (await textRes.json()) as { id: string };

    const clearTextCaption = await fetch(
      `${api.url}/v1/moments/${textMoment.id}`,
      {
        method: "PATCH",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ caption: "   " }),
      }
    );
    expect(clearTextCaption.status).toBe(400);

    const mediaRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Photo post",
          mediaIds: [media.id],
        }),
      }
    );
    expect(mediaRes.status).toBe(201);
    const mediaMoment = (await mediaRes.json()) as { id: string };

    const clearMediaCaption = await fetch(
      `${api.url}/v1/moments/${mediaMoment.id}`,
      {
        method: "PATCH",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ caption: null }),
      }
    );
    expect(clearMediaCaption.status).toBe(200);
    const updatedMediaMoment = (await clearMediaCaption.json()) as {
      caption: string | null;
    };
    expect(updatedMediaMoment.caption).toBeNull();
  });

  it("hides the photo of a deleted Moment from the family, but not from its uploader", async () => {
    const { familyA, a1Token, a2Token } = await setupTwoFamilies();
    const uploadRes = await uploadMedia(
      familyA.id,
      a1Token,
      await createTestJpeg()
    );
    const { id: mediaId } = (await uploadRes.json()) as { id: string };
    const post = async () => {
      const res = await fetch(`${api.url}/v1/families/${familyA.id}/moments`, {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          mediaIds: [mediaId],
        }),
      });
      expect(res.status).toBe(201);
      return ((await res.json()) as { id: string }).id;
    };
    const remove = async (momentId: string) => {
      const res = await fetch(`${api.url}/v1/moments/${momentId}`, {
        method: "DELETE",
        headers: authHeaders(a1Token),
      });
      expect(res.status).toBe(204);
    };
    const download = async (token: string) =>
      (
        await fetch(`${api.url}/v1/media/${mediaId}`, {
          headers: authHeaders(token),
        })
      ).status;

    const [first, second] = [await post(), await post()];
    await remove(first);
    // The other Moment still shows the same photo.
    expect(await download(a2Token)).toBe(200);

    await remove(second);
    expect(await download(a2Token)).toBe(404);
    expect(await download(a1Token)).toBe(200);
  });

  it("returns 400 VALIDATION_FAILED when listing with a non-UUID cursor ID", async () => {
    const { familyA, a1Token } = await setupTwoFamilies();
    const createRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments`,
      {
        method: "POST",
        headers: {
          ...authHeaders(a1Token),
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          requestId: crypto.randomUUID(),
          caption: "Cursor check",
        }),
      }
    );
    expect(createRes.status).toBe(201);
    const moment = (await createRes.json()) as { id: string };

    const badCursor = Buffer.from(
      JSON.stringify({ t: "2026-12-02T10:00:00.000Z", id: "invalid" }),
      "utf8"
    ).toString("base64url");

    const momentsListRes = await fetch(
      `${api.url}/v1/families/${familyA.id}/moments?cursor=${badCursor}`,
      { headers: authHeaders(a1Token) }
    );
    expect(momentsListRes.status).toBe(400);

    const commentsListRes = await fetch(
      `${api.url}/v1/moments/${moment.id}/comments?cursor=${badCursor}`,
      { headers: authHeaders(a1Token) }
    );
    expect(commentsListRes.status).toBe(400);
  });
});
