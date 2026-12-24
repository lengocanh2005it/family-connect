/**
 * Security regression suite v1 (W2-B5, T12, Section 12.2).
 *
 * `ROUTES` has one entry for every HTTP route the real AppModule registers.
 * The first test lists the routes Fastify actually mounts and fails when one
 * has no entry here, or when an entry names a route that no longer exists.
 * CI runs this file with `bun run test:e2e`, so a new route without an entry
 * fails CI.
 *
 * Added an endpoint? Add one entry, keyed `"<METHOD> <path as registered>"`:
 *   - `{ request }` for a route that reads or writes Family data. `request`
 *     gets the ids of a Family A fixture (see `Ids`) and returns the path and
 *     body a client sends. The suite then checks that:
 *       1. an active Member of Family A is not refused (a control, so a wrong
 *          path or body cannot make the outsider test pass by accident),
 *       2. a user from Family B gets the outsider 404 (`expectOutsider404`),
 *       3. Family A's own Member gets that 404 once they leave Family A,
 *          so the owner or author check alone cannot pass the test,
 *       4. a random id that does not exist gets that same 404.
 *     Add `leaverAllowed: "reason"` only when step 3 must not apply.
 *     Add `actor: "owner"` when the valid control caller must be the Family
 *     Owner (or the fixture author/share owner); steps 1 and 3 then use the
 *     Owner token and deactivate the Owner, keeping outsider checks intact.
 *   - `{ exempt: "reason" }` for a route with no Family resource in it.
 *   - `public: true` on a route anyone may call without an access token
 *     (health, landing pages, register and login, and logout, which acts on
 *     the refresh token in the body). Every other route, exempt or not, is
 *     checked to answer 401 without one.
 * Need a new kind of id? Add it to `Ids`, build it in `arrangeTwoFamilies` and
 * give it a random value in `guessedIds`.
 */
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { FastifyAdapter } from "@nestjs/platform-fastify";
import sharp from "sharp";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

interface Ids {
  familyId: string;
  /** Family A's Owner, who has a profile picture. */
  ownerId: string;
  /** An active Member of Family A (transfer/remove target). */
  memberId: string;
  /** An active location share owned by Family A's Owner. */
  shareId: string;
  placeId: string;
  /** Family A's group conversation. */
  conversationId: string;
  /** A Moment posted by Family A's Owner. */
  momentId: string;
  /** A comment by Family A's Owner on that Moment. */
  commentId: string;
  /** A photo uploaded to Family A by its Owner. */
  mediaId: string;
  /** A notification in Family A for its Owner. */
  notificationId: string;
  /** An outstanding Family Invite of Family A. */
  inviteId: string;
}

interface ClientRequest {
  path: string;
  /** Sent as JSON. */
  body?: unknown;
  /** Sent as multipart instead of `body`; built per request. */
  form?: () => Promise<FormData>;
}

type RouteEntry =
  | { exempt: string; public?: boolean; anonymousBody?: unknown }
  | {
      request: (ids: Ids) => ClientRequest;
      /**
       * Whose token the control and leaver steps use. Defaults to the active
       * Member; routes whose valid caller must be the Family Owner (or the
       * fixture author/share owner, who is the Owner) set "owner".
       */
      actor?: "member" | "owner";
      /** Why a Member who left Family A may still call it (checked as 2xx). */
      leaverAllowed?: string;
    };

const inOneHour = () => new Date(Date.now() + 3_600_000);

/** A tiny real JPEG, so the upload control passes image validation. */
const photo = sharp({
  create: { width: 8, height: 8, channels: 3, background: "#4080c0" },
})
  .jpeg()
  .toBuffer();

async function photoForm(): Promise<FormData> {
  const form = new FormData();
  const bytes = new Uint8Array(await photo);
  form.append("file", new Blob([bytes], { type: "image/jpeg" }), "photo.jpg");
  return form;
}

const ROUTES: Record<string, RouteEntry> = {
  "GET /health": {
    exempt: "Public liveness probe, no user data.",
    public: true,
  },
  "GET /join": {
    public: true,
    exempt:
      "Public invite landing page; the token stays in the browser fragment and no user data is served.",
  },
  "GET /.well-known/assetlinks.json": {
    public: true,
    exempt:
      "Public Android App Links declaration; serves only the configured certificate fingerprints.",
  },
  "POST /v1/auth/register": {
    exempt: "Anonymous; creates the caller only.",
    public: true,
  },
  "POST /v1/auth/login": {
    exempt: "Anonymous; returns the caller's tokens.",
    public: true,
  },
  "POST /v1/auth/refresh": {
    exempt: "Acts on the caller's own token.",
    // A well-formed but unknown token, so the 401 comes from the token check.
    anonymousBody: { refreshToken: `${"A".repeat(42)}A` },
  },
  "POST /v1/auth/logout": {
    exempt: "Acts on the caller's own token.",
    // 204 for any token, known or not: it ends the session it names, if any.
    public: true,
  },
  "GET /v1/me": { exempt: "The caller's own Profile, id from the JWT." },
  "PATCH /v1/me": { exempt: "The caller's own Profile, id from the JWT." },
  "PUT /v1/me/avatar": {
    exempt: "The caller's own picture, id from the JWT.",
  },
  "DELETE /v1/me/avatar": {
    exempt: "The caller's own picture, id from the JWT.",
  },
  "GET /v1/profiles/:id/avatar": {
    request: ({ ownerId }) => ({ path: `/v1/profiles/${ownerId}/avatar` }),
  },
  "GET /v1/me/privacy": {
    exempt:
      "Own Profile only, derived from JWT; isolation tested in privacy.e2e-spec.ts.",
  },
  "POST /v1/me/sharing/stop-all": {
    exempt: "Own Profile only; isolation tested in privacy.e2e-spec.ts.",
  },
  "POST /v1/me/deletion-requests": {
    exempt: "Own Profile only; isolation tested in privacy.e2e-spec.ts.",
  },
  "POST /v1/families": { exempt: "Creates a new Family owned by the caller." },
  "GET /v1/families": { exempt: "Lists only the caller's own Families." },
  "POST /v1/invites/claim": {
    exempt:
      "Joins by secret Family Invite token, so the caller is not a Member yet; outsider and reuse cases are covered in family.e2e-spec.ts.",
  },
  "POST /v1/invites/preview": {
    exempt:
      "Reads by secret Family Invite token, so the caller is not a Member yet; JWT, expiry, reuse and read-only cases are covered in invite-preview.e2e-spec.ts.",
  },

  "GET /v1/families/:id": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}` }),
  },
  "GET /v1/families/:id/members": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/members` }),
  },
  "PUT /v1/families/:id/members/me/status": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/members/me/status`,
      body: { text: "At school", ttlSeconds: 3600 },
    }),
  },
  "DELETE /v1/families/:id/members/me/status": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/members/me/status`,
    }),
  },
  "GET /v1/families/:id/members/changes": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/members/changes`,
    }),
  },
  "POST /v1/families/:id/invites": {
    actor: "owner",
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/invites`,
      body: {},
    }),
  },
  "GET /v1/families/:id/invites": {
    actor: "owner",
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/invites`,
    }),
  },
  "POST /v1/families/:id/invites/:inviteId/revoke": {
    actor: "owner",
    request: ({ familyId, inviteId }) => ({
      path: `/v1/families/${familyId}/invites/${inviteId}/revoke`,
    }),
  },
  "GET /v1/families/:id/locations": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/locations` }),
  },
  "POST /v1/families/:id/places": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/places`,
      body: {
        name: "New place",
        lat: 0,
        lon: 0,
        radius: 100,
        visibility: "SHARED",
      },
    }),
  },
  "GET /v1/families/:id/places": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/places`,
    }),
  },
  "GET /v1/families/:id/places/:placeId": {
    request: ({ familyId, placeId }) => ({
      path: `/v1/families/${familyId}/places/${placeId}`,
    }),
  },
  "PATCH /v1/families/:id/places/:placeId": {
    actor: "owner",
    request: ({ familyId, placeId }) => ({
      path: `/v1/families/${familyId}/places/${placeId}`,
      body: { name: "Updated place" },
    }),
  },
  "DELETE /v1/families/:id/places/:placeId": {
    actor: "owner",
    request: ({ familyId, placeId }) => ({
      path: `/v1/families/${familyId}/places/${placeId}`,
    }),
  },
  "POST /v1/families/:id/checkins": {
    request: ({ familyId, placeId }) => ({
      path: `/v1/families/${familyId}/checkins`,
      body: {
        placeId,
        requestId: crypto.randomUUID(),
        type: "IN",
        source: "MANUAL",
      },
    }),
  },
  "GET /v1/families/:id/checkins": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/checkins`,
    }),
  },
  "POST /v1/families/:id/leave": {
    actor: "owner",
    request: ({ familyId, memberId }) => ({
      path: `/v1/families/${familyId}/leave`,
      body: { requestId: crypto.randomUUID(), transferToUserId: memberId },
    }),
  },
  "POST /v1/families/:id/dissolve": {
    actor: "owner",
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/dissolve`,
      body: { requestId: crypto.randomUUID() },
    }),
  },
  "DELETE /v1/families/:id/members/:userId": {
    actor: "owner",
    request: ({ familyId, memberId }) => ({
      path: `/v1/families/${familyId}/members/${memberId}`,
      body: { requestId: crypto.randomUUID() },
    }),
  },
  "POST /v1/shares": {
    request: ({ familyId }) => ({
      path: "/v1/shares",
      body: {
        familyId,
        expiry: inOneHour().toISOString(),
        commandId: crypto.randomUUID(),
      },
    }),
  },
  "PATCH /v1/shares/:id": {
    actor: "owner",
    request: ({ shareId }) => ({
      path: `/v1/shares/${shareId}`,
      body: { visibilityMode: "FAMILY" },
    }),
  },
  "PUT /v1/shares/:id/location": {
    actor: "owner",
    request: ({ shareId }) => ({
      path: `/v1/shares/${shareId}/location`,
      body: {
        sampleId: crypto.randomUUID(),
        seq: 0,
        lat: 10.762622,
        lon: 106.660172,
        accuracy: 12,
        capturedAt: new Date().toISOString(),
      },
    }),
  },
  "POST /v1/shares/:id/stop": {
    actor: "owner",
    request: ({ shareId }) => ({ path: `/v1/shares/${shareId}/stop` }),
    leaverAllowed:
      "Only revokes access, so it leaks nothing; the share owner can always stop. Leaving also stops the leaver's shares (W2-N5).",
  },
  "GET /v1/families/:id/conversations/group": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/conversations/group`,
    }),
  },
  "POST /v1/families/:id/conversations/direct": {
    // The Owner opens the DM: `memberId` is the default caller, and a DM with
    // yourself is a 400.
    actor: "owner",
    request: ({ familyId, memberId }) => ({
      path: `/v1/families/${familyId}/conversations/direct`,
      body: { userId: memberId },
    }),
  },
  "GET /v1/conversations/:id/messages": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/messages`,
    }),
  },
  "GET /v1/conversations/:id/messages/changes": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/messages/changes`,
    }),
  },
  "POST /v1/conversations/:id/messages": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/messages`,
      body: { clientMessageId: crypto.randomUUID(), body: "Synthetic text" },
    }),
  },
  "POST /v1/conversations/:id/read": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/read`,
      body: {},
    }),
  },
  "POST /v1/families/:id/media": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/media`,
      form: photoForm,
    }),
  },
  "GET /v1/media/:id": {
    request: ({ mediaId }) => ({ path: `/v1/media/${mediaId}` }),
    // #42: unattached media is uploader-only, so the control is its uploader.
    actor: "owner",
  },
  "POST /v1/families/:id/moments": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/moments`,
      body: { requestId: crypto.randomUUID(), caption: "Synthetic moment" },
    }),
  },
  "GET /v1/families/:id/moments": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/moments` }),
  },
  "GET /v1/families/:id/moments/changes": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/moments/changes`,
    }),
  },
  "PATCH /v1/moments/:id": {
    actor: "owner",
    request: ({ momentId }) => ({
      path: `/v1/moments/${momentId}`,
      body: { caption: "Edited caption" },
    }),
  },
  "DELETE /v1/moments/:id": {
    actor: "owner",
    request: ({ momentId }) => ({ path: `/v1/moments/${momentId}` }),
  },
  "POST /v1/moments/:id/comments": {
    request: ({ momentId }) => ({
      path: `/v1/moments/${momentId}/comments`,
      body: { body: "Synthetic comment" },
    }),
  },
  "GET /v1/moments/:id/comments": {
    request: ({ momentId }) => ({ path: `/v1/moments/${momentId}/comments` }),
  },
  "PUT /v1/moments/:id/reaction": {
    request: ({ momentId }) => ({
      path: `/v1/moments/${momentId}/reaction`,
      body: { type: "LIKE" },
    }),
  },
  "DELETE /v1/moments/:id/reaction": {
    request: ({ momentId }) => ({ path: `/v1/moments/${momentId}/reaction` }),
  },
  "PATCH /v1/comments/:id": {
    actor: "owner",
    request: ({ commentId }) => ({
      path: `/v1/comments/${commentId}`,
      body: { body: "Edited comment" },
    }),
  },
  "DELETE /v1/comments/:id": {
    actor: "owner",
    request: ({ commentId }) => ({ path: `/v1/comments/${commentId}` }),
  },
  "GET /v1/notifications": {
    exempt:
      "The caller's own inbox, id from the JWT; other users' rows and left Families are covered in notifications.e2e-spec.ts.",
  },
  "GET /v1/notifications/changes": {
    exempt:
      "The caller's own inbox, id from the JWT; other users' rows, cursors and left Families are covered in sync-notifications.e2e-spec.ts.",
  },
  "GET /v1/notifications/unread-count": {
    exempt: "Counts the caller's own inbox, id from the JWT.",
  },
  "POST /v1/notifications/read-all": {
    exempt: "Marks only the caller's own inbox, id from the JWT.",
  },
  "POST /v1/notifications/:id/read": {
    // The fixture notification belongs to the Owner's inbox.
    actor: "owner",
    request: ({ notificationId }) => ({
      path: `/v1/notifications/${notificationId}/read`,
    }),
  },
};

/** Splits a `ROUTES` key into its HTTP method and registered path. */
function parseRoute(route: string): { method: string; pattern: string } {
  const [method, pattern] = route.split(" ");
  return { method, pattern };
}

type RouteRecord = { method: string; url: string; handler: unknown };

/** Every route Fastify mounts, recorded as the routes are added. */
function recordRoutes(adapter: FastifyAdapter): RouteRecord[] {
  const routes: RouteRecord[] = [];
  adapter.getInstance().addHook("onRoute", ({ method, url, handler }) => {
    for (const verb of [method].flat())
      routes.push({ method: verb, url, handler });
  });
  return routes;
}

/**
 * `METHOD url` keys, without the HEAD route Fastify adds next to each GET (the
 * GET entry covers it). Fastify 5 passes no flag for that twin to `onRoute`,
 * but builds it from a copy of the GET's options, so it shares the GET's
 * handler. A HEAD registered on purpose has its own handler and stays listed.
 */
function routeKeys(routes: RouteRecord[]): string[] {
  const getHandlers = new Map(
    routes.filter((r) => r.method === "GET").map((r) => [r.url, r.handler])
  );
  const keys = routes
    .filter(
      (r) => !(r.method === "HEAD" && getHandlers.get(r.url) === r.handler)
    )
    .map((r) => `${r.method} ${r.url}`);
  return [...new Set(keys)].sort();
}

/** Ids nobody created, as a client guessing them would send. */
function guessedIds(): Ids {
  return {
    familyId: crypto.randomUUID(),
    ownerId: crypto.randomUUID(),
    memberId: crypto.randomUUID(),
    shareId: crypto.randomUUID(),
    placeId: crypto.randomUUID(),
    conversationId: crypto.randomUUID(),
    momentId: crypto.randomUUID(),
    commentId: crypto.randomUUID(),
    mediaId: crypto.randomUUID(),
    notificationId: crypto.randomUUID(),
    inviteId: crypto.randomUUID(),
  };
}

/** True when `path` fills the `:params` of the registered `pattern`. */
function matchesPattern(pattern: string, path: string): boolean {
  const regex = pattern.replaceAll(/:[^/]+/g, "[^/]+");
  return new RegExp(`^${regex}$`).test(path);
}

describe("Route security table (T12)", () => {
  let api: TestApp;
  let mediaDir: string;
  let registered: string[];

  beforeAll(async () => {
    mediaDir = await mkdtemp(path.join(tmpdir(), "fc-route-security-"));
    const adapter = new FastifyAdapter();
    const routes = recordRoutes(adapter);
    api = await startTestApp({
      adapter,
      // Each case logs in twice; keep the login limit out of the way.
      env: { MEDIA_STORAGE_DIR: mediaDir, RATE_LIMIT_LOGIN_IP: "1000/60" },
    });
    registered = routeKeys(routes);
  });

  afterAll(async () => {
    await api?.close();
    if (mediaDir) await rm(mediaDir, { recursive: true, force: true });
  }, 15_000);

  it("has an entry for every registered route, and no stale entries", () => {
    const listed = Object.keys(ROUTES);
    expect(registered.length).toBeGreaterThan(0);
    // `missingFromTable`: add an entry to ROUTES. `stale`: delete it.
    expect({
      missingFromTable: registered.filter((route) => !listed.includes(route)),
      stale: listed.filter((route) => !registered.includes(route)),
    }).toEqual({ missingFromTable: [], stale: [] });
  });

  it("serves every versioned route under /v1", () => {
    expect(
      registered.filter(
        (route) =>
          !parseRoute(route).pattern.startsWith("/v1/") &&
          !parseRoute(route).pattern.startsWith("/.")
      )
    ).toEqual(["GET /health", "GET /join"]);
  });

  it("answers 401 without a token on every route that is not public", async () => {
    const arranged = await arrangeTwoFamilies();
    const unauthenticated: string[] = [];
    for (const [route, entry] of Object.entries(ROUTES)) {
      if ("public" in entry && entry.public) continue;
      const { method, pattern } = parseRoute(route);
      // Real ids where the table has a request, so the only refusal can be the
      // missing token; a route without one is reached by its pattern.
      const path =
        "request" in entry
          ? entry.request(arranged.ids).path
          : pattern.replaceAll(/:[^/]+/g, () => crypto.randomUUID());
      const anonymousBody =
        "anonymousBody" in entry ? entry.anonymousBody : undefined;
      const response = await fetch(`${api.url}${path}`, {
        method,
        headers: {
          ...clientHeaders,
          ...(anonymousBody !== undefined && {
            "Content-Type": "application/json",
          }),
        },
        body:
          anonymousBody === undefined
            ? undefined
            : JSON.stringify(anonymousBody),
      });
      if (response.status !== 401)
        unauthenticated.push(`${route}: ${response.status}`);
    }
    expect(unauthenticated).toEqual([]);
  });

  async function send(
    method: string,
    token: string,
    { path, body, form }: ClientRequest
  ): Promise<Response> {
    const headers: Record<string, string> = {
      ...clientHeaders,
      Authorization: `Bearer ${token}`,
    };
    if (body !== undefined) headers["Content-Type"] = "application/json";
    return fetch(`${api.url}${path}`, {
      method,
      headers,
      body: form
        ? await form()
        : body === undefined
          ? undefined
          : JSON.stringify(body),
    });
  }

  /**
   * Family A, whose Owner holds an active share, a group chat, a photo, a
   * Moment, a comment and a notification; and Family B, whose Owner is the outsider.
   */
  async function arrangeTwoFamilies() {
    const owner = await createUser(api.prisma, { displayName: "Owner A" });
    const member = await createUser(api.prisma, { displayName: "Member A" });
    const family = await createFamily(api.prisma, { owner, members: [member] });
    const outsider = await createUser(api.prisma, { displayName: "Owner B" });
    await createFamily(api.prisma, { owner: outsider });
    const ownerToken = await loginAs(api.url, owner);
    const memberToken = await loginAs(api.url, member);

    const share = await api.prisma.locationShare.create({
      data: {
        family_id: family.id,
        owner_user_id: owner.id,
        command_id: crypto.randomUUID(),
        expires_at: inOneHour(),
      },
    });
    const place = await api.prisma.savedPlace.create({
      data: {
        family_id: family.id,
        created_by: owner.id,
        name: "Fixture place",
        lat: 0,
        lon: 0,
        radius: 100,
        visibility: "SHARED",
      },
    });
    const conversation = await api.prisma.conversation.create({
      data: { family_id: family.id, type: "GROUP", group_family_id: family.id },
    });
    const upload = await send("POST", ownerToken, {
      path: `/v1/families/${family.id}/media`,
      form: photoForm,
    });
    expect(upload.status).toBe(201);
    const media = (await upload.json()) as { id: string };
    const picture = await send("PUT", ownerToken, {
      path: "/v1/me/avatar",
      form: photoForm,
    });
    expect(picture.status).toBe(200);
    const moment = await api.prisma.moment.create({
      data: {
        family_id: family.id,
        author_id: owner.id,
        request_id: crypto.randomUUID(),
        caption: "Synthetic moment",
      },
    });
    // Attach the uploaded photo to the Moment, so every active Family member
    // may read it (the outsider and leaver checks below still apply).
    await api.prisma.momentMedia.create({
      data: { moment_id: moment.id, media_id: media.id },
    });
    const comment = await api.prisma.momentComment.create({
      data: { moment_id: moment.id, author_id: owner.id, body: "Hello" },
    });
    const notification = await api.prisma.notification.create({
      data: {
        recipient_id: owner.id,
        family_id: family.id,
        event_type: "GROUP_MESSAGES",
        entity_type: "CONVERSATION",
        entity_id: conversation.id,
        latest_at: new Date(),
        dedup_key: `GROUP_MESSAGES:${conversation.id}`,
      },
    });
    const invite = await api.prisma.familyInvite.create({
      data: {
        family_id: family.id,
        created_by: owner.id,
        token_hash: `route-security-${crypto.randomUUID()}`,
        expires_at: inOneHour(),
      },
    });

    return {
      ids: {
        familyId: family.id,
        ownerId: owner.id,
        memberId: member.id,
        shareId: share.id,
        placeId: place.id,
        conversationId: conversation.id,
        momentId: moment.id,
        commentId: comment.id,
        mediaId: media.id,
        notificationId: notification.id,
        inviteId: invite.id,
      } satisfies Ids,
      ownerToken,
      memberToken,
      outsiderToken: await loginAs(api.url, outsider),
      /** Ends the given actor's membership; their token and resources stay. */
      leaveFamily: (actor: "owner" | "member" = "member") =>
        api.prisma.familyMember.update({
          where: {
            family_id_user_id: {
              family_id: family.id,
              user_id: actor === "owner" ? owner.id : member.id,
            },
          },
          data: { status: "INACTIVE" },
        }),
    };
  }

  const sensitive = Object.entries(ROUTES).flatMap(([route, entry]) =>
    "request" in entry ? [{ route, ...parseRoute(route), ...entry }] : []
  );

  describe.each(sensitive)(
    "$route",
    ({ method, pattern, request, actor, leaverAllowed }) => {
      const controlActor = actor ?? "member";
      const tokenOf = (a: Awaited<ReturnType<typeof arrangeTwoFamilies>>) =>
        controlActor === "owner" ? a.ownerToken : a.memberToken;

      it("builds a request for this route", () => {
        const { path } = request(guessedIds());
        expect(matchesPattern(pattern, path)).toBe(true);
      });

      it(`lets the active ${controlActor === "owner" ? "Owner" : "Member"} of Family A through (control)`, async () => {
        const arranged = await arrangeTwoFamilies();
        const response = await send(
          method,
          tokenOf(arranged),
          request(arranged.ids)
        );
        expect(response.status).toBeLessThan(300);
      });

      it("hides Family A from a user of Family B", async () => {
        const { ids, outsiderToken } = await arrangeTwoFamilies();
        await expectOutsider404(
          await send(method, outsiderToken, request(ids))
        );
      });

      // The same caller, owner and author as the control, minus membership:
      // only the Family check can turn this into a 404.
      if (leaverAllowed) {
        it(`still serves a Member who left Family A: ${leaverAllowed}`, async () => {
          const arranged = await arrangeTwoFamilies();
          await arranged.leaveFamily(controlActor);
          const response = await send(
            method,
            tokenOf(arranged),
            request(arranged.ids)
          );
          expect(response.status).toBeLessThan(300);
        });
      } else {
        it("hides Family A from a Member who left it", async () => {
          const arranged = await arrangeTwoFamilies();
          await arranged.leaveFamily(controlActor);
          await expectOutsider404(
            await send(method, tokenOf(arranged), request(arranged.ids))
          );
        });
      }

      it("answers a guessed id with the same 404", async () => {
        const arranged = await arrangeTwoFamilies();
        await expectOutsider404(
          await send(method, tokenOf(arranged), request(guessedIds()))
        );
      });
    }
  );
});
