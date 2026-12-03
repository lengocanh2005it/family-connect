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
import { mkdir, writeFile } from "node:fs/promises";
import path from "node:path";
import { FastifyAdapter } from "@nestjs/platform-fastify";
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
  peerId: string;
  conversationId: string;
  momentId: string;
  commentId: string;
  mediaId: string;
}

interface ClientRequest {
  path: string;
  body?: unknown;
  multipart?: boolean;
}

type RouteEntry =
  | { exempt: string }
  | { request: (ids: Ids) => ClientRequest; pending?: string };

const IN_ONE_HOUR = () => new Date(Date.now() + 3_600_000).toISOString();
const TEST_PNG = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=",
  "base64"
);
const ROUTE_MEDIA_PATH = "route-security.png";

function imageForm() {
  const form = new FormData();
  form.append("file", new Blob([TEST_PNG], { type: "image/png" }), "test.png");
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
  "GET /v1/families/:id/conversations/group": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/conversations/group`,
    }),
  },
  "POST /v1/conversations/:id/messages": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/messages`,
      body: { clientMessageId: crypto.randomUUID(), body: "Synthetic text" },
    }),
  },
  "GET /v1/conversations/:id/messages": {
    request: ({ conversationId }) => ({
      path: `/v1/conversations/${conversationId}/messages`,
    }),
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
      body: { caption: "Updated moment" },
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
      body: { body: "Updated comment" },
    }),
  },
  "DELETE /v1/comments/:id": {
    request: ({ commentId }) => ({ path: `/v1/comments/${commentId}` }),
  },
  "POST /v1/families/:id/media": {
    request: ({ familyId }) => ({
      path: `/v1/families/${familyId}/media`,
      body: imageForm(),
      multipart: true,
    }),
  },
  "GET /v1/media/:id": {
    request: ({ mediaId }) => ({ path: `/v1/media/${mediaId}` }),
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
  let registered: string[];

  beforeAll(async () => {
    const adapter = new FastifyAdapter();
    const routes = recordRoutes(adapter);
    api = await startTestApp({
      adapter,
      env: {
        RATE_LIMIT_LOGIN_IP: "1000/60",
        RATE_LIMIT_LOGIN_EMAIL: "1000/60",
        RATE_LIMIT_REGISTER_IP: "1000/60",
        RATE_LIMIT_INVITE_CLAIM_IP: "1000/60",
        RATE_LIMIT_INVITE_CLAIM_PROFILE: "1000/60",
      },
    });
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

  /** Family A with representative rows for every family-scoped route. */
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
      data: {
        family_id: family.id,
        type: "GROUP",
        group_family_id: family.id,
      },
    });
    const moment = await api.prisma.moment.create({
      data: {
        family_id: family.id,
        author_id: owner.id,
        request_id: crypto.randomUUID(),
        caption: "Synthetic moment",
      },
    });
    const comment = await api.prisma.momentComment.create({
      data: {
        moment_id: moment.id,
        author_id: owner.id,
        body: "Synthetic comment",
      },
    });
    const mediaPath = path.resolve(process.cwd(), "var/media");
    await mkdir(mediaPath, { recursive: true });
    await writeFile(path.join(mediaPath, ROUTE_MEDIA_PATH), TEST_PNG);
    const media = await api.prisma.mediaObject.create({
      data: {
        family_id: family.id,
        uploader_id: owner.id,
        storage_path: ROUTE_MEDIA_PATH,
        mime_type: "image/png",
        size_bytes: TEST_PNG.length,
      },
    });
    const outsider = await createUser(api.prisma, { displayName: "Owner B" });
    await createFamily(api.prisma, { owner: outsider });
    return {
      ids: {
        familyId: family.id,
        shareId: share.id,
        peerId: peer.id,
        conversationId: conversation.id,
        momentId: moment.id,
        commentId: comment.id,
        mediaId: media.id,
      } satisfies Ids,
      memberToken: await loginAs(api.url, owner),
      outsiderToken: await loginAs(api.url, outsider),
    };
  }

  function send(
    route: string,
    token: string,
    { path, body, multipart }: ClientRequest
  ) {
    const [method] = route.split(" ");
    const requestBody: BodyInit | undefined = multipart
      ? (body as FormData)
      : body === undefined
        ? undefined
        : JSON.stringify(body);
    return fetch(`${api.url}${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body === undefined || multipart
          ? {}
          : { "Content-Type": "application/json" }),
      },
      body: requestBody,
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
