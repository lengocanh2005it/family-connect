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
 *       3. a random id that does not exist gets that same 404.
 *   - `{ exempt: "reason" }` for a route with no Family resource in it.
 * Need a new kind of id? Add it to `Ids`, build it in `arrangeFamilyA` and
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
  /** An active location share owned by Family A's Owner. */
  shareId: string;
  /** Family A's group conversation. */
  conversationId: string;
  /** A Moment posted by Family A's Owner. */
  momentId: string;
  /** A comment by Family A's Owner on that Moment. */
  commentId: string;
  /** A photo uploaded to Family A by its Owner. */
  mediaId: string;
}

interface ClientRequest {
  path: string;
  /** JSON-encoded unless it is `FormData`, which is sent as multipart. */
  body?: unknown;
}

type RouteEntry = { exempt: string } | { request: (ids: Ids) => ClientRequest };

const IN_ONE_HOUR = () => new Date(Date.now() + 3_600_000).toISOString();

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
  "GET /health": { exempt: "Public liveness probe, no user data." },
  "POST /v1/auth/register": { exempt: "Anonymous; creates the caller only." },
  "POST /v1/auth/login": { exempt: "Anonymous; returns the caller's tokens." },
  "POST /v1/auth/refresh": { exempt: "Acts on the caller's own token." },
  "POST /v1/auth/logout": { exempt: "Acts on the caller's own token." },
  "GET /v1/me": { exempt: "The caller's own Profile, id from the JWT." },
  "PATCH /v1/me": { exempt: "The caller's own Profile, id from the JWT." },
  "POST /v1/families": { exempt: "Creates a new Family owned by the caller." },
  "GET /v1/families": { exempt: "Lists only the caller's own Families." },
  "POST /v1/invites/claim": {
    exempt:
      "Joins by secret Family Invite token, so the caller is not a Member yet; outsider and reuse cases are covered in family.e2e-spec.ts.",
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
  "GET /v1/conversations/:id/messages": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/messages`,
    }),
  },
  "POST /v1/conversations/:id/messages": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/messages`,
      body: { clientMessageId: crypto.randomUUID(), body: "Synthetic text" },
    }),
  },
  "POST /v1/families/:id/media": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/media`,
      body: photoForm,
    }),
  },
  "GET /v1/media/:id": {
    request: ({ mediaId }) => ({ path: `/v1/media/${mediaId}` }),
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
  "PATCH /v1/moments/:id": {
    request: ({ momentId }) => ({
      path: `/v1/moments/${momentId}`,
      body: { caption: "Edited caption" },
    }),
  },
  "DELETE /v1/moments/:id": {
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
  "PATCH /v1/comments/:id": {
    request: ({ commentId }) => ({
      path: `/v1/comments/${commentId}`,
      body: { body: "Edited comment" },
    }),
  },
  "DELETE /v1/comments/:id": {
    request: ({ commentId }) => ({ path: `/v1/comments/${commentId}` }),
  },
};

/** Every `METHOD url` Fastify mounts, recorded as the routes are added. */
function recordRoutes(adapter: FastifyAdapter): string[] {
  const routes: string[] = [];
  adapter.getInstance().addHook("onRoute", ({ method, url }) => {
    for (const verb of [method].flat()) routes.push(`${verb} ${url}`);
  });
  return routes;
}

/** Drops the HEAD route Fastify adds next to each GET; the GET entry covers it. */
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
    conversationId: crypto.randomUUID(),
    momentId: crypto.randomUUID(),
    commentId: crypto.randomUUID(),
    mediaId: crypto.randomUUID(),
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
    registered = withoutHeadTwins(routes);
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

  function send(route: string, token: string, { path, body }: ClientRequest) {
    const [method] = route.split(" ");
    const isForm = body instanceof FormData;
    return fetch(`${api.url}${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined || isForm
          ? {}
          : { "Content-Type": "application/json" }),
      },
      body: isForm || body === undefined ? body : JSON.stringify(body),
    });
  }

  /** Resolves a request whose body is built lazily (a multipart form). */
  async function resolve(request: ClientRequest): Promise<ClientRequest> {
    return typeof request.body === "function"
      ? { ...request, body: await (request.body as () => Promise<unknown>)() }
      : request;
  }

  /**
   * Family A with an Owner holding an active share, a group chat, a photo, a
   * Moment and a comment, plus a second Member; Family B outside it.
   */
  async function arrangeFamilyA() {
    const owner = await createUser(api.prisma, { displayName: "Owner A" });
    const peer = await createUser(api.prisma, { displayName: "Member A" });
    const family = await createFamily(api.prisma, { owner, members: [peer] });
    const outsider = await createUser(api.prisma, { displayName: "Owner B" });
    await createFamily(api.prisma, { owner: outsider });
    const memberToken = await loginAs(api.url, owner);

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
    const upload = await send("POST", memberToken, {
      path: `/v1/families/${family.id}/media`,
      body: await photoForm(),
    });
    expect(upload.status).toBe(201);
    const media = (await upload.json()) as { id: string };
    const moment = await api.prisma.moment.create({
      data: {
        family_id: family.id,
        author_id: owner.id,
        request_id: crypto.randomUUID(),
        caption: "Synthetic moment",
      },
    });
    const comment = await api.prisma.momentComment.create({
      data: { moment_id: moment.id, author_id: owner.id, body: "Hello" },
    });

    return {
      ids: {
        familyId: family.id,
        shareId: share.id,
        conversationId: conversation.id,
        momentId: moment.id,
        commentId: comment.id,
        mediaId: media.id,
      } satisfies Ids,
      memberToken,
      outsiderToken: await loginAs(api.url, outsider),
    };
  }

  const sensitive = Object.entries(ROUTES).flatMap(([route, entry]) =>
    "request" in entry ? [{ route, request: entry.request }] : []
  );

  describe.each(sensitive)("$route", ({ route, request }) => {
    it("builds a request for this route", () => {
      const { path } = request(guessedIds());
      expect(matchesPattern(route.split(" ")[1], path)).toBe(true);
    });

    it("lets an active Member of Family A through (control)", async () => {
      const { ids, memberToken } = await arrangeFamilyA();
      const response = await send(
        route,
        memberToken,
        await resolve(request(ids))
      );
      expect(response.status).toBeLessThan(300);
    });

    it("hides Family A from a user of Family B", async () => {
      const { ids, outsiderToken } = await arrangeFamilyA();
      const response = await send(
        route,
        outsiderToken,
        await resolve(request(ids))
      );
      await expectOutsider404(response);
    });

    it("answers a guessed id with the same 404", async () => {
      const { memberToken } = await arrangeFamilyA();
      const guessed = await resolve(request(guessedIds()));
      await expectOutsider404(await send(route, memberToken, guessed));
    });
  });
});
