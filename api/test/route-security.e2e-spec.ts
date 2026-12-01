/**
 * Security regression suite v1 (W2-B5, T12, Section 12.2).
 *
 * `ROUTES` has one entry for every HTTP route the real AppModule registers.
 * The first test lists the routes Fastify actually mounts and fails when one
 * has no entry here, or when an entry names a route that no longer exists.
 *
 * Added an endpoint? Add one entry, keyed `"<METHOD> <path as registered>"`:
 *   - `{ request }` for a route that reads or writes Family data. `request`
 *     gets the ids of a Family A fixture (see `Ids`) and returns the path and
 *     body a client sends. The suite then checks that:
 *       1. an active Member of Family A is not refused (a control, so a wrong
 *          path or body cannot make the outsider test pass by accident),
 *       2. a user from Family B gets the outsider 404 (`expectOutsider404`),
 *       3. a random id that does not exist gets that same 404.
 *   - `{ exempt: "reason" }` for a route with no Family resource in it.
 *   - `{ pending: "reason", request }` for a stub that cannot answer 404 yet.
 *     Its checks run as `it.failing`, so they go red once the route works:
 *     then delete `pending` and keep the entry.
 * Need a new kind of id (for example a conversation)? Add it to `Ids`, build
 * it in `arrangeFamilyA` and give it a random value in `guessedIds`.
 */
import { FastifyAdapter } from "@nestjs/platform-fastify";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  uploadPhoto,
  type TestApp,
} from "./support/index.js";

interface Ids {
  familyId: string;
  /** An active location share owned by Family A's Owner. */
  shareId: string;
  /** Another active Member of Family A. */
  peerId: string;
  /** Family A's group conversation. */
  conversationId: string;
  /** A notification in the inbox of Family A's Owner. */
  notificationId: string;
  /** A photo Family A's Owner uploaded to Family A. */
  mediaId: string;
  /** A SHARED saved place of Family A's Owner. */
  placeId: string;
  /** An open Family Invite Family A's Owner created. */
  inviteId: string;
  /** A moment Family A's Owner posted (with its own photo, not `mediaId`). */
  momentId: string;
  /** A comment Family A's Owner wrote on `momentId`. */
  commentId: string;
}

interface ClientRequest {
  path: string;
  body?: unknown;
}

type RouteEntry =
  | { exempt: string }
  | { request: (ids: Ids) => ClientRequest; pending?: string };

const IN_ONE_HOUR = () => new Date(Date.now() + 3_600_000).toISOString();

const ROUTES: Record<string, RouteEntry> = {
  "GET /health": { exempt: "Public liveness probe, no user data." },
  "POST /v1/auth/register": { exempt: "Anonymous; creates the caller only." },
  "POST /v1/auth/login": { exempt: "Anonymous; returns the caller's tokens." },
  "POST /v1/auth/refresh": { exempt: "Acts on the caller's own token." },
  "POST /v1/auth/logout": { exempt: "Acts on the caller's own token." },
  "GET /v1/me": { exempt: "The caller's own Profile, id from the JWT." },
  "PATCH /v1/me": { exempt: "The caller's own Profile, id from the JWT." },
  "POST /v1/families": { exempt: "Creates a new Family owned by the caller." },
  "GET /v1/families": { exempt: "Lists only the caller's own Families." },
  "GET /v1/notifications": { exempt: "The caller's own inbox." },
  "GET /v1/notifications/unread-count": { exempt: "The caller's own inbox." },
  "POST /v1/notifications/read-all": { exempt: "The caller's own inbox." },
  "POST /v1/invites/claim": {
    exempt:
      "No Family id: holding the token is the grant. Unknown, used, expired and revoked tokens share one 410 (invite-claim.e2e-spec.ts).",
  },
  "GET /v1/notifications/changes": {
    exempt:
      "The caller's own inbox; the cursor is bound to the caller (another user's gives 400).",
  },

  "GET /v1/families/:id": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}` }),
  },
  "GET /v1/families/:id/members": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/members` }),
  },
  "POST /v1/families/:id/invites": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/invites`,
      body: {},
    }),
  },
  "DELETE /v1/families/:id/invites/:inviteId": {
    request: ({ familyId, inviteId }) => ({
      path: `/v1/families/${familyId}/invites/${inviteId}`,
    }),
  },
  "GET /v1/families/:id/members/changes": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/members/changes`,
    }),
  },
  "POST /v1/families/:id/leave": {
    // The control is the Owner with a Member left: 409, not 404.
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/leave` }),
  },
  "POST /v1/families/:id/transfer-ownership": {
    request: ({ familyId, peerId }) => ({
      path: `/v1/families/${familyId}/transfer-ownership`,
      body: { userId: peerId },
    }),
  },
  "DELETE /v1/families/:id/members/:userId": {
    request: ({ familyId, peerId }) => ({
      path: `/v1/families/${familyId}/members/${peerId}`,
    }),
  },
  "GET /v1/families/:id/locations": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/locations` }),
  },
  "POST /v1/shares": {
    request: ({ familyId }) => ({
      path: "/v1/shares",
      body: { familyId, expiry: IN_ONE_HOUR(), commandId: crypto.randomUUID() },
    }),
  },
  "PATCH /v1/shares/:id": {
    pending: "Stub that throws until the update-share task lands.",
    request: ({ shareId }) => ({
      path: `/v1/shares/${shareId}`,
      body: { visibilityMode: "FAMILY" },
    }),
  },
  "PUT /v1/shares/:id/location": {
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
    request: ({ shareId }) => ({ path: `/v1/shares/${shareId}/stop` }),
  },
  "GET /v1/families/:id/conversations/group": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/conversations/group`,
    }),
  },
  "GET /v1/families/:id/conversations/direct": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/conversations/direct`,
    }),
  },
  "POST /v1/families/:id/conversations/direct": {
    request: ({ familyId, peerId }) => ({
      path: `/v1/families/${familyId}/conversations/direct`,
      body: { userId: peerId },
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
  "POST /v1/families/:id/media": {
    // A JSON body: the control gets 415, an outsider 404 before the body is read.
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/media`,
      body: {},
    }),
  },
  "GET /v1/media/:id": {
    request: ({ mediaId }) => ({ path: `/v1/media/${mediaId}` }),
  },
  "POST /v1/families/:id/moments": {
    request: ({ familyId, mediaId }) => ({
      path: `/v1/families/${familyId}/moments`,
      body: { requestId: crypto.randomUUID(), mediaIds: [mediaId] },
    }),
  },
  "GET /v1/families/:id/moments": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/moments` }),
  },
  "GET /v1/moments/:id": {
    request: ({ momentId }) => ({ path: `/v1/moments/${momentId}` }),
  },
  "PATCH /v1/moments/:id": {
    request: ({ momentId }) => ({
      path: `/v1/moments/${momentId}`,
      body: { caption: "Edited caption" },
    }),
  },
  "DELETE /v1/moments/:id": {
    request: ({ momentId }) => ({ path: `/v1/moments/${momentId}` }),
  },
  "GET /v1/moments/:id/comments": {
    request: ({ momentId }) => ({ path: `/v1/moments/${momentId}/comments` }),
  },
  "POST /v1/moments/:id/comments": {
    request: ({ momentId }) => ({
      path: `/v1/moments/${momentId}/comments`,
      body: { requestId: crypto.randomUUID(), body: "Synthetic comment" },
    }),
  },
  "PATCH /v1/moments/:id/comments/:commentId": {
    request: ({ momentId, commentId }) => ({
      path: `/v1/moments/${momentId}/comments/${commentId}`,
      body: { body: "Edited comment" },
    }),
  },
  "DELETE /v1/moments/:id/comments/:commentId": {
    request: ({ momentId, commentId }) => ({
      path: `/v1/moments/${momentId}/comments/${commentId}`,
    }),
  },
  "PUT /v1/moments/:id/reaction": {
    request: ({ momentId }) => ({
      path: `/v1/moments/${momentId}/reaction`,
      body: { type: "LOVE" },
    }),
  },
  "DELETE /v1/moments/:id/reaction": {
    request: ({ momentId }) => ({ path: `/v1/moments/${momentId}/reaction` }),
  },
  "POST /v1/families/:id/places": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/places`,
      body: {
        requestId: crypto.randomUUID(),
        name: "Synthetic place",
        lat: 10.5,
        lon: 106.5,
        visibility: "SHARED",
      },
    }),
  },
  "GET /v1/families/:id/places": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/places` }),
  },
  "PATCH /v1/families/:id/places/:placeId": {
    request: ({ familyId, placeId }) => ({
      path: `/v1/families/${familyId}/places/${placeId}`,
      body: { name: "Renamed place" },
    }),
  },
  "DELETE /v1/families/:id/places/:placeId": {
    request: ({ familyId, placeId }) => ({
      path: `/v1/families/${familyId}/places/${placeId}`,
    }),
  },
  "POST /v1/families/:id/checkins": {
    request: ({ familyId, placeId }) => ({
      path: `/v1/families/${familyId}/checkins`,
      body: { requestId: crypto.randomUUID(), placeId, type: "IN" },
    }),
  },
  "GET /v1/families/:id/checkins": {
    request: ({ familyId }) => ({ path: `/v1/families/${familyId}/checkins` }),
  },
  "POST /v1/notifications/:id/read": {
    request: ({ notificationId }) => ({
      path: `/v1/notifications/${notificationId}/read`,
    }),
  },
};

/** Every `METHOD url` Fastify mounts, without the HEAD twins of GET routes. */
function recordRoutes(adapter: FastifyAdapter): string[] {
  const routes: string[] = [];
  adapter.getInstance().addHook("onRoute", ({ method, url }) => {
    for (const verb of [method].flat()) routes.push(`${verb} ${url}`);
  });
  return routes;
}

function withoutHeadTwins(routes: string[]): string[] {
  const all = new Set(routes);
  return [...all]
    .filter((route) => {
      const [verb, url] = route.split(" ");
      return !(verb === "HEAD" && all.has(`GET ${url}`));
    })
    .sort();
}

/** Ids nobody created, as a client guessing them would send. */
function guessedIds(): Ids {
  return {
    familyId: crypto.randomUUID(),
    shareId: crypto.randomUUID(),
    peerId: crypto.randomUUID(),
    conversationId: crypto.randomUUID(),
    notificationId: crypto.randomUUID(),
    mediaId: crypto.randomUUID(),
    placeId: crypto.randomUUID(),
    inviteId: crypto.randomUUID(),
    momentId: crypto.randomUUID(),
    commentId: crypto.randomUUID(),
  };
}

/** True when `path` fills the `:params` of the registered `pattern`. */
function matchesPattern(pattern: string, path: string): boolean {
  const regex = pattern.replaceAll(/:[^/]+/g, "[^/]+");
  return new RegExp(`^${regex}$`).test(path);
}

describe("Route security table (T12)", () => {
  let api: TestApp;
  let registered: string[];

  beforeAll(async () => {
    const adapter = new FastifyAdapter();
    const routes = recordRoutes(adapter);
    api = await startTestApp({ adapter });
    registered = withoutHeadTwins(routes);
  });

  afterAll(async () => {
    await api?.close();
  });

  it("has an entry for every registered route, and no stale entries", () => {
    const listed = Object.keys(ROUTES);
    expect(registered.length).toBeGreaterThan(0);
    // `missingFromTable`: add an entry to ROUTES. `stale`: delete it.
    expect({
      missingFromTable: registered.filter((route) => !listed.includes(route)),
      stale: listed.filter((route) => !registered.includes(route)),
    }).toEqual({ missingFromTable: [], stale: [] });
  });

  /**
   * Family A with an Owner holding an active share, a group chat, an inbox
   * row, a shared place, an open invite and a moment with a comment, and a
   * second Member; Family B outside it.
   */
  async function arrangeFamilyA() {
    const owner = await createUser(api.prisma, { displayName: "Owner A" });
    const peer = await createUser(api.prisma, { displayName: "Member A" });
    const family = await createFamily(api.prisma, { owner, members: [peer] });
    const share = await api.prisma.locationShare.create({
      data: {
        family_id: family.id,
        owner_user_id: owner.id,
        command_id: crypto.randomUUID(),
        expires_at: new Date(Date.now() + 3_600_000),
      },
    });
    const conversation = await api.prisma.conversation.create({
      data: { family_id: family.id, type: "GROUP", group_family_id: family.id },
    });
    const notification = await api.prisma.notification.create({
      data: {
        recipient_id: owner.id,
        family_id: family.id,
        event_type: "MEMBER_JOINED",
        entity_type: "PROFILE",
        entity_id: peer.id,
        actor_id: peer.id,
        latest_at: new Date(),
      },
    });
    const place = await api.prisma.savedPlace.create({
      data: {
        family_id: family.id,
        created_by: owner.id,
        request_id: crypto.randomUUID(),
        name: "Home",
        name_key: "home",
        lat: 10.5,
        lon: 106.5,
        visibility: "SHARED",
      },
    });
    const outsider = await createUser(api.prisma, { displayName: "Owner B" });
    await createFamily(api.prisma, { owner: outsider });
    const memberToken = await loginAs(api.url, owner);
    const uploaded = await uploadPhoto(api.url, memberToken, family.id);
    const { id: mediaId } = (await uploaded.json()) as { id: string };
    const content = await arrangeContent(memberToken, family.id);
    return {
      ids: {
        familyId: family.id,
        shareId: share.id,
        peerId: peer.id,
        conversationId: conversation.id,
        notificationId: notification.id,
        mediaId,
        placeId: place.id,
        ...content,
      } satisfies Ids,
      memberToken,
      outsiderToken: await loginAs(api.url, outsider),
    };
  }

  /** An invite, a moment and a comment, made through the API by the Owner. */
  async function arrangeContent(token: string, familyId: string) {
    const post = (path: string, body: unknown) =>
      fetch(`${api.url}/v1${path}`, {
        method: "POST",
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${token}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(body),
      }).then((res) => res.json() as Promise<{ id: string }>);
    const photo = await uploadPhoto(api.url, token, familyId);
    const { id: photoId } = (await photo.json()) as { id: string };
    const { id: inviteId } = await post(`/families/${familyId}/invites`, {});
    const { id: momentId } = await post(`/families/${familyId}/moments`, {
      requestId: crypto.randomUUID(),
      mediaIds: [photoId],
    });
    const { id: commentId } = await post(`/moments/${momentId}/comments`, {
      requestId: crypto.randomUUID(),
      body: "Synthetic comment",
    });
    return { inviteId, momentId, commentId };
  }

  function send(route: string, token: string, { path, body }: ClientRequest) {
    const [method] = route.split(" ");
    return fetch(`${api.url}${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  const sensitive = Object.entries(ROUTES).flatMap(([route, entry]) =>
    "request" in entry ? [{ route, ...entry }] : []
  );

  describe.each(sensitive)("$route", ({ route, request, pending }) => {
    const refusal = pending ? it.failing : it;

    it("builds a request for this route", () => {
      const { path } = request(guessedIds());
      expect(matchesPattern(route.split(" ")[1], path)).toBe(true);
    });

    it("lets an active Member of Family A through (control)", async () => {
      const { ids, memberToken } = await arrangeFamilyA();
      const response = await send(route, memberToken, request(ids));
      expect(response.status).not.toBe(404);
    });

    refusal("hides Family A from a user of Family B", async () => {
      const { ids, outsiderToken } = await arrangeFamilyA();
      await expectOutsider404(await send(route, outsiderToken, request(ids)));
    });

    refusal("answers a guessed id with the same 404", async () => {
      const { memberToken } = await arrangeFamilyA();
      const guessed = request(guessedIds());
      await expectOutsider404(await send(route, memberToken, guessed));
    });
  });
});
