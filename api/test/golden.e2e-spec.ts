import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  TEST_PASSWORD,
  type TestApp,
} from "./support/index.js";
import {
  expectGolden,
  normalize,
  uncheckedGoldenFiles,
  updatingGolden,
} from "./support/golden.js";
import { startSyncTestApp, syncClient } from "./support/sync.js";

/**
 * Golden responses for every endpoint the Android app calls (#158, SEC-14).
 * Each test seeds the same data, calls the real API and compares the
 * normalized body with `contracts/golden/<name>.json`. The app decodes the
 * same files with its production DTOs. Rewrite them with
 * `UPDATE_GOLDEN=1 bun run test:e2e -- golden`.
 */
describe("Golden contract responses (#158)", () => {
  let api: TestApp;
  let client: ReturnType<typeof syncClient>;

  beforeAll(async () => {
    // No settle window, so a sync cursor stops at the last row sent.
    api = await startSyncTestApp();
    client = syncClient(api);
  });

  afterAll(async () => {
    await api?.close();
  });

  const call = (token: string, path: string, method = "GET", body?: object) =>
    client.call(token, path, method, body);

  const post = (path: string, body: object) =>
    fetch(`${api.url}/v1${path}`, {
      method: "POST",
      headers: { ...clientHeaders, "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });

  /** Checks the status, then the body against its golden file. */
  async function golden(name: string, response: Response, status: number) {
    const body = await response.json();
    expect({ status: response.status, body }).toEqual({ status, body });
    expectGolden(name, body);
    return body as Record<string, unknown>;
  }

  /**
   * Alice owns the Family and Bob is its only other Member, so every list has
   * one fixed order (members sort by role, then join time).
   */
  async function seed() {
    const alice = await createUser(api.prisma, { displayName: "Alice" });
    const bob = await createUser(api.prisma, { displayName: "Bob" });
    const family = await createFamily(api.prisma, {
      owner: alice,
      members: [bob],
      name: "Golden family",
    });
    const aliceToken = await loginAs(api.url, alice);
    const bobToken = await loginAs(api.url, bob);
    const group = (await (
      await call(aliceToken, `/families/${family.id}/conversations/group`)
    ).json()) as { id: string };
    return { alice, bob, family, aliceToken, bobToken, group };
  }

  const send = async (token: string, conversationId: string, body: string) =>
    (await (
      await call(token, `/conversations/${conversationId}/messages`, "POST", {
        clientMessageId: crypto.randomUUID(),
        body,
      })
    ).json()) as { id: string };

  describe("normalize", () => {
    it("numbers ids by first appearance and hides times, tokens, cursors", () => {
      const a = crypto.randomUUID();
      const b = crypto.randomUUID();
      expect(
        normalize({
          id: a,
          items: [{ id: b, ownerId: a, email: `${b}@example.test` }],
          createdAt: new Date().toISOString(),
          accessToken: "eyJ.x.y",
          nextCursor: "opaque",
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
        accessToken: "<token>",
        nextCursor: "<cursor>",
        count: 2,
        readAt: null,
      });
    });
  });

  it("health", async () => {
    await golden("health", await fetch(`${api.url}/health`), 200);
  });

  it("auth: register, login, refresh, logout", async () => {
    await golden(
      "auth-register",
      await post("/auth/register", {
        email: "golden@example.test",
        password: TEST_PASSWORD,
        displayName: "Golden",
      }),
      201
    );
    const login = await golden(
      "auth-login",
      await post("/auth/login", {
        email: "golden@example.test",
        password: TEST_PASSWORD,
      }),
      200
    );
    const refreshed = await golden(
      "auth-refresh",
      await post("/auth/refresh", { refreshToken: login.refreshToken }),
      200
    );
    // Logout answers 204 with no body, so it has no golden file.
    const logout = await post("/auth/logout", {
      refreshToken: refreshed.refreshToken,
    });
    expect(logout.status).toBe(204);
  });

  it("profile, families and members", async () => {
    const { family, aliceToken } = await seed();
    await golden("me", await call(aliceToken, "/me"), 200);
    await golden("families", await call(aliceToken, "/families"), 200);
    await golden(
      "family-members",
      await call(aliceToken, `/families/${family.id}/members`),
      200
    );
  });

  it("group chat: conversation, send, history page", async () => {
    const { family, aliceToken, group } = await seed();
    await golden(
      "conversation-group",
      await call(aliceToken, `/families/${family.id}/conversations/group`),
      200
    );
    await golden(
      "message-send",
      await call(aliceToken, `/conversations/${group.id}/messages`, "POST", {
        clientMessageId: crypto.randomUUID(),
        body: "Hello family",
      }),
      201
    );
    await send(aliceToken, group.id, "Second message");
    // limit=1 so the page carries a nextCursor.
    await golden(
      "messages-page",
      await call(aliceToken, `/conversations/${group.id}/messages?limit=1`),
      200
    );
  });

  it("message changes with an upsert and a tombstone", async () => {
    const { aliceToken, bobToken, group } = await seed();
    const first = await send(aliceToken, group.id, "Soon deleted");
    const path = `/conversations/${group.id}/messages/changes`;
    const snapshot = await client.sync(bobToken, path);
    await api.prisma.message.update({
      where: { id: first.id },
      data: { deleted_at: new Date() },
    });
    await send(aliceToken, group.id, "After the snapshot");
    const query = new URLSearchParams({ since: snapshot.nextCursor });
    await golden(
      "message-changes",
      await call(bobToken, `${path}?${query}`),
      200
    );
  });

  it("location message: send, history page, changes", async () => {
    const { aliceToken, bobToken, group } = await seed();
    const path = `/conversations/${group.id}/messages`;
    await send(aliceToken, group.id, "Where are you?");
    // The cursor stops at a real row, so only the location is a change.
    const snapshot = await client.sync(bobToken, `${path}/changes`);
    // Synthetic coordinates only, captured a minute ago (no future fixes).
    await golden(
      "message-send-location",
      await call(aliceToken, path, "POST", {
        clientMessageId: crypto.randomUUID(),
        type: "LOCATION",
        location: {
          lat: 12.5,
          lon: 100.25,
          accuracy: 15,
          capturedAt: new Date(Date.now() - 60_000).toISOString(),
        },
      }),
      201
    );
    // One page with a TEXT and a LOCATION message side by side.
    await golden("messages-page-location", await call(bobToken, path), 200);
    const query = new URLSearchParams({ since: snapshot.nextCursor });
    await golden(
      "message-changes-location",
      await call(bobToken, `${path}/changes?${query}`),
      200
    );
  });

  it("direct conversations: open and list", async () => {
    const { bob, family, aliceToken } = await seed();
    await golden(
      "conversation-direct-open",
      await call(
        aliceToken,
        `/families/${family.id}/conversations/direct`,
        "POST",
        {
          userId: bob.id,
        }
      ),
      200
    );
    await golden(
      "conversations-direct",
      await call(aliceToken, `/families/${family.id}/conversations/direct`),
      200
    );
  });

  it("notifications: inbox page, unread count, mark read", async () => {
    const { bob, family, aliceToken, bobToken, group } = await seed();
    await send(aliceToken, group.id, "Group news");
    const dm = (await (
      await call(
        aliceToken,
        `/families/${family.id}/conversations/direct`,
        "POST",
        {
          userId: bob.id,
        }
      )
    ).json()) as { id: string };
    await send(aliceToken, dm.id, "Just for you");

    const page = await golden(
      "notifications-page",
      await call(bobToken, "/notifications"),
      200
    );
    await golden(
      "notifications-unread-count",
      await call(bobToken, "/notifications/unread-count"),
      200
    );
    const [newest] = page.items as { id: string }[];
    // Both mark-read routes answer 204 with no body.
    expect(
      (await call(bobToken, `/notifications/${newest!.id}/read`, "POST")).status
    ).toBe(204);
    expect(
      (await call(bobToken, "/notifications/read-all", "POST")).status
    ).toBe(204);
  });

  describe("error envelopes", () => {
    it("400 VALIDATION_FAILED", async () => {
      await golden(
        "error-400-validation",
        await post("/auth/register", {
          email: "not-an-email",
          password: TEST_PASSWORD,
          displayName: "Golden",
        }),
        400
      );
    });

    it("400 SYNC_CURSOR_INVALID", async () => {
      const { aliceToken, group } = await seed();
      await golden(
        "error-400-sync-cursor-invalid",
        await call(
          aliceToken,
          `/conversations/${group.id}/messages/changes?since=not-a-cursor`
        ),
        400
      );
    });

    it("401 without a token", async () => {
      await golden(
        "error-401",
        await fetch(`${api.url}/v1/me`, { headers: clientHeaders }),
        401
      );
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
        await post("/auth/register", {
          email: user.email,
          password: TEST_PASSWORD,
          displayName: "Again",
        }),
        409
      );
    });

    it("409 CLIENT_MESSAGE_ID_REUSED", async () => {
      const { aliceToken, group } = await seed();
      const path = `/conversations/${group.id}/messages`;
      const clientMessageId = crypto.randomUUID();
      await call(aliceToken, path, "POST", { clientMessageId, body: "one" });
      await golden(
        "error-409-client-message-id-reused",
        await call(aliceToken, path, "POST", { clientMessageId, body: "two" }),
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
  // test decode a response the API no longer sends.
  it("has no stale golden file", () => {
    if (updatingGolden) return;
    expect(uncheckedGoldenFiles()).toEqual([]);
  });
});
