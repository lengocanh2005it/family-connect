import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import sharp from "sharp";
import { NotificationPort } from "../src/modules/notifications/application/notification.port.js";
import {
  expectGolden,
  normalize,
  uncheckedGoldenFiles,
} from "./support/golden.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  TEST_PASSWORD,
  type TestApp,
} from "./support/index.js";

/**
 * Golden responses for the endpoints the Android app decodes (#158, SEC-14).
 * Each test seeds the same data, calls the real API and compares the
 * normalized body with `contracts/golden/<name>.json`. The app's
 * `GoldenContractTest` decodes the same files with its production DTOs.
 * Rewrite them with `UPDATE_GOLDEN=1 bun run test:e2e -- golden`
 * (see `contracts/golden/README.md`).
 */
describe("Golden contract responses (#158)", () => {
  let api: TestApp;
  let mediaDir: string;

  beforeAll(async () => {
    mediaDir = await mkdtemp(path.join(tmpdir(), "fc-golden-e2e-"));
    api = await startTestApp({
      env: { MEDIA_STORAGE_DIR: mediaDir, RATE_LIMIT_LOGIN_IP: "1000/60" },
    });
  });

  afterAll(async () => {
    await api?.close();
    if (mediaDir) await rm(mediaDir, { recursive: true, force: true });
  });

  function call(
    token: string | null,
    route: string,
    method = "GET",
    body?: unknown
  ) {
    return fetch(`${api.url}/v1${route}`, {
      method,
      headers: {
        ...clientHeaders,
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  /** Checks the status, then the body against its golden file. */
  async function golden(name: string, response: Response, status: number) {
    const body = await response.json();
    expect({ status: response.status, body }).toEqual({ status, body });
    expectGolden(name, body);
    return body as Record<string, unknown>;
  }

  /** Alice owns the Family and Bob is its only other Member. */
  async function seed() {
    const alice = await createUser(api.prisma, { displayName: "Alice" });
    const bob = await createUser(api.prisma, { displayName: "Bob" });
    const family = await createFamily(api.prisma, {
      owner: alice,
      members: [bob],
      name: "Golden family",
    });
    const [aliceToken, bobToken] = await Promise.all([
      loginAs(api.url, alice),
      loginAs(api.url, bob),
    ]);
    return { alice, bob, family, aliceToken, bobToken };
  }

  describe("normalize", () => {
    it("numbers ids by first appearance and hides times, tokens, cursors, sizes", () => {
      const a = crypto.randomUUID();
      const b = crypto.randomUUID();
      expect(
        normalize({
          id: a,
          items: [{ id: b, ownerId: a, email: `${b}@example.test` }],
          createdAt: new Date().toISOString(),
          accessToken: "eyJ.x.y",
          token: "invite",
          nextCursor: "opaque",
          sizeBytes: 4711,
          count: 2,
          readAt: null,
        })
      ).toEqual({
        id: "00000000-0000-4000-8000-000000000001",
        items: [
          {
            id: "00000000-0000-4000-8000-000000000002",
            ownerId: "00000000-0000-4000-8000-000000000001",
            email: "00000000-0000-4000-8000-000000000002@example.test",
          },
        ],
        createdAt: "2026-01-01T00:00:00.000Z",
        accessToken: "<accessToken>",
        token: "<token>",
        nextCursor: "<nextCursor>",
        sizeBytes: 1024,
        count: 2,
        readAt: null,
      });
    });
  });

  it("health", async () => {
    await golden("health", await fetch(`${api.url}/health`), 200);
  });

  it("auth: register, login, refresh", async () => {
    await golden(
      "auth-register",
      await call(null, "/auth/register", "POST", {
        email: "golden@example.test",
        password: TEST_PASSWORD,
        displayName: "Golden",
      }),
      201
    );
    const login = await golden(
      "auth-login",
      await call(null, "/auth/login", "POST", {
        email: "golden@example.test",
        password: TEST_PASSWORD,
      }),
      200
    );
    await golden(
      "auth-refresh",
      await call(null, "/auth/refresh", "POST", {
        refreshToken: login.refreshToken,
      }),
      200
    );
  });

  it("profile, families, members, invites", async () => {
    const { family, aliceToken } = await seed();
    await golden("me", await call(aliceToken, "/me"), 200);
    await golden("families", await call(aliceToken, "/families"), 200);
    await golden(
      "family-members",
      await call(aliceToken, `/families/${family.id}/members`),
      200
    );
    const invite = await golden(
      "invite-create",
      await call(aliceToken, `/families/${family.id}/invites`, "POST", {}),
      201
    );
    const carol = await createUser(api.prisma, { displayName: "Carol" });
    const carolToken = await loginAs(api.url, carol);
    await golden(
      "invite-preview",
      await call(carolToken, "/invites/preview", "POST", {
        token: invite.token,
      }),
      200
    );
    await golden(
      "invite-claim",
      await call(carolToken, "/invites/claim", "POST", {
        token: invite.token,
      }),
      201
    );

    const dave = await createUser(api.prisma, { displayName: "Dave" });
    await golden(
      "family-create",
      await call(await loginAs(api.url, dave), "/families", "POST", {
        name: "New family",
        requestId: crypto.randomUUID(),
      }),
      201
    );
  });

  it("own profile: update, privacy overview, deletion request", async () => {
    const { bob, family, aliceToken } = await seed();
    await golden(
      "me-update",
      await call(aliceToken, "/me", "PATCH", { displayName: "Alice A." }),
      200
    );
    // An active share, so the overview carries a session and a viewer.
    const share = await call(aliceToken, "/shares", "POST", {
      familyId: family.id,
      recipients: [bob.id],
      expiry: new Date(Date.now() + 30 * 60_000).toISOString(),
      commandId: crypto.randomUUID(),
    });
    expect(share.status).toBe(201);
    await golden("me-privacy", await call(aliceToken, "/me/privacy"), 200);
    await golden(
      "deletion-request",
      await call(aliceToken, "/me/deletion-requests", "POST", {
        requestId: crypto.randomUUID(),
      }),
      200
    );
  });

  it("saved places and check-ins", async () => {
    const { family, aliceToken, bobToken } = await seed();
    const places = `/families/${family.id}/places`;
    const checkins = `/families/${family.id}/checkins`;
    // Synthetic coordinates only.
    const place = await golden(
      "place-create",
      await call(aliceToken, places, "POST", {
        name: "Synthetic school",
        description: "Main gate",
        lat: 12.5,
        lon: 100.25,
        radius: 150,
        visibility: "SHARED",
      }),
      201
    );
    await golden("places", await call(bobToken, places), 200);
    const first = await golden(
      "checkin-create",
      await call(aliceToken, checkins, "POST", {
        placeId: place.id,
        requestId: crypto.randomUUID(),
        type: "IN",
        source: "MANUAL",
        lat: 12.5,
        lon: 100.25,
        accuracy: 10,
      }),
      201
    );
    // An hour older, so the newest-first page has one fixed order.
    await api.prisma.checkin.update({
      where: { id: String(first.id) },
      data: { created_at: new Date(Date.now() - 3_600_000) },
    });
    const second = await call(aliceToken, checkins, "POST", {
      placeId: place.id,
      requestId: crypto.randomUUID(),
      type: "OUT",
      source: "MANUAL",
    });
    expect(second.status).toBe(201);
    // limit=1 so the page carries a nextCursor.
    await golden(
      "checkins-page",
      await call(bobToken, `${checkins}?limit=1`),
      200
    );
  });

  it("location shares and family locations", async () => {
    const { bob, family, aliceToken, bobToken } = await seed();
    const share = await golden(
      "share-create",
      await call(aliceToken, "/shares", "POST", {
        familyId: family.id,
        recipients: [bob.id],
        expiry: new Date(Date.now() + 30 * 60_000).toISOString(),
        commandId: crypto.randomUUID(),
      }),
      201
    );
    await golden(
      "share-update",
      await call(aliceToken, `/shares/${String(share.id)}`, "PATCH", {
        visibilityMode: "FAMILY",
      }),
      200
    );
    // Synthetic coordinates only.
    const publish = await call(
      aliceToken,
      `/shares/${String(share.id)}/location`,
      "PUT",
      {
        sampleId: crypto.randomUUID(),
        seq: 1,
        lat: 12.5,
        lon: 100.25,
        accuracy: 15,
        capturedAt: new Date(Date.now() - 1_000).toISOString(),
        batteryPct: 80,
      }
    );
    expect(publish.status).toBe(204);
    await golden(
      "family-locations",
      await call(bobToken, `/families/${family.id}/locations`),
      200
    );
  });

  it("group chat: conversation, send, history page", async () => {
    const { family, aliceToken } = await seed();
    const group = await golden(
      "conversation-group",
      await call(aliceToken, `/families/${family.id}/conversations/group`),
      200
    );
    const messages = `/conversations/${String(group.id)}/messages`;
    const first = await golden(
      "message-send",
      await call(aliceToken, messages, "POST", {
        clientMessageId: crypto.randomUUID(),
        body: "Hello family",
      }),
      201
    );
    // An hour older, so the newest-first page has one fixed order.
    await api.prisma.message.update({
      where: { id: String(first.id) },
      data: { created_at: new Date(Date.now() - 3_600_000) },
    });
    await call(aliceToken, messages, "POST", {
      clientMessageId: crypto.randomUUID(),
      body: "Second message",
    });
    // limit=1 so the page carries a nextCursor.
    await golden(
      "messages-page",
      await call(aliceToken, `${messages}?limit=1`),
      200
    );
  });

  it("moments: upload, create, feed, edit, comments", async () => {
    const { alice, family, aliceToken, bobToken } = await seed();
    // A non-null avatar, so the golden file carries its JSON type.
    await api.prisma.profile.update({
      where: { id: alice.id },
      data: { avatar_path: "avatars/alice.jpg" },
    });
    const jpeg = await sharp({
      create: { width: 64, height: 48, channels: 3, background: "#78b4dc" },
    })
      .jpeg()
      .toBuffer();
    const form = new FormData();
    form.append(
      "file",
      new Blob([new Uint8Array(jpeg)], { type: "image/jpeg" }),
      "photo.jpg"
    );
    const media = await golden(
      "media-upload",
      await fetch(`${api.url}/v1/families/${family.id}/media`, {
        method: "POST",
        headers: { ...clientHeaders, Authorization: `Bearer ${aliceToken}` },
        body: form,
      }),
      201
    );
    const moment = await golden(
      "moment-create",
      await call(aliceToken, `/families/${family.id}/moments`, "POST", {
        requestId: crypto.randomUUID(),
        caption: "Picnic",
        mediaIds: [media.id],
        placeName: "Synthetic park",
        lat: 12.5,
        lon: 100.25,
      }),
      201
    );
    const momentRoute = `/moments/${String(moment.id)}`;
    await golden(
      "moment-update",
      await call(aliceToken, momentRoute, "PATCH", { caption: "Picnic day" }),
      200
    );
    const comment = await golden(
      "comment-create",
      await call(bobToken, `${momentRoute}/comments`, "POST", {
        body: "Lovely",
      }),
      201
    );
    await golden(
      "comment-update",
      await call(bobToken, `/comments/${String(comment.id)}`, "PATCH", {
        body: "Lovely day",
      }),
      200
    );
    await golden(
      "comments-page",
      await call(aliceToken, `${momentRoute}/comments`),
      200
    );
    await golden(
      "reaction-set",
      await call(bobToken, `${momentRoute}/reaction`, "PUT", { type: "LOVE" }),
      200
    );
    await golden(
      "reaction-remove",
      await call(aliceToken, `${momentRoute}/reaction`, "DELETE"),
      200
    );
    // Bob's view: the counts and his own reaction as a string.
    await golden(
      "moments-page",
      await call(bobToken, `/families/${family.id}/moments`),
      200
    );
  });

  it("notifications: inbox page, unread count", async () => {
    const { alice, bob, family, aliceToken, bobToken } = await seed();
    const moment = await call(
      aliceToken,
      `/families/${family.id}/moments`,
      "POST",
      { requestId: crypto.randomUUID(), caption: "Picnic" }
    );
    expect(moment.status).toBe(201);
    const momentId = ((await moment.json()) as { id: string }).id;
    const comment = await call(
      bobToken,
      `/moments/${momentId}/comments`,
      "POST",
      {
        body: "Lovely",
      }
    );
    expect(comment.status).toBe(201);
    const commentId = ((await comment.json()) as { id: string }).id;
    const port = api.app.get(NotificationPort);
    // An older row, so limit=1 leaves a nextCursor.
    await port.notify({
      type: "MEMBER_JOINED",
      familyId: family.id,
      actorId: bob.id,
      entityId: bob.id,
      occurredAt: new Date(Date.now() - 3_600_000),
    });
    // Written through the port because the moments module does not call it
    // yet; once it does, this replay is a no-op (same type and entity).
    await port.notify({
      type: "COMMENT_ADDED",
      familyId: family.id,
      actorId: bob.id,
      entityId: commentId,
      parentId: momentId,
      recipientIds: [alice.id],
    });
    await golden(
      "notifications-page",
      await call(aliceToken, "/notifications?limit=1"),
      200
    );
    await golden(
      "notifications-unread-count",
      await call(aliceToken, "/notifications/unread-count"),
      200
    );
  });

  describe("error envelopes", () => {
    it("400 VALIDATION_FAILED", async () => {
      await golden(
        "error-400-validation",
        await call(null, "/auth/register", "POST", {
          email: "not-an-email",
          password: TEST_PASSWORD,
          displayName: "Golden",
        }),
        400
      );
    });

    it("401 without a token", async () => {
      await golden("error-401", await call(null, "/me"), 401);
    });

    it("404 for an outsider", async () => {
      const { family } = await seed();
      const outsider = await createUser(api.prisma, { displayName: "Mallory" });
      await createFamily(api.prisma, { owner: outsider });
      await golden(
        "error-404",
        await call(
          await loginAs(api.url, outsider),
          `/families/${family.id}/members`
        ),
        404
      );
    });

    it("409 EMAIL_ALREADY_EXISTS", async () => {
      const user = await createUser(api.prisma);
      await golden(
        "error-409-email-exists",
        await call(null, "/auth/register", "POST", {
          email: user.email,
          password: TEST_PASSWORD,
          displayName: "Again",
        }),
        409
      );
    });

    it("426 APP_UPDATE_REQUIRED", async () => {
      await golden(
        "error-426",
        await fetch(`${api.url}/v1/me`, {
          headers: { ...clientHeaders, "X-Client-Version": "0.0.1" },
        }),
        426
      );
    });
  });

  // Runs last: a golden file that no test produces would make the Android
  // test decode a response the API no longer sends. It needs the whole spec,
  // so it fails when the run is filtered with -t.
  it("has no stale golden file", () => {
    expect(uncheckedGoldenFiles()).toEqual([]);
  });
});
