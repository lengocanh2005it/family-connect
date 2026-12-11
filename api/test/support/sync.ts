import { SyncClock, SyncCursors } from "../../src/shared/sync-cursor.js";
import { clientHeaders, startTestApp, type TestApp } from "./test-app.js";

export type SyncPageBody<T> = {
  changes: T[];
  tombstones: { id: string; deletedAt: string }[];
  nextCursor: string;
  hasMore: boolean;
};

/** The app without the settle window, so a cursor stops at the last row sent. */
export const startSyncTestApp = (env?: Record<string, string>) =>
  startTestApp({
    env,
    override: (builder) =>
      builder.overrideProvider(SyncCursors).useFactory({
        factory: (clock: SyncClock) => new SyncCursors(clock, 0),
        inject: [SyncClock],
      }),
  });

/** GET a sync route with an optional cursor and limit. */
export function getChanges(
  api: TestApp,
  token: string,
  path: string,
  { since, limit }: { since?: string; limit?: number } = {}
): Promise<Response> {
  const query = new URLSearchParams();
  if (since !== undefined) query.set("since", since);
  if (limit !== undefined) query.set("limit", String(limit));
  return fetch(`${api.url}/v1${path}?${query}`, {
    headers: { ...clientHeaders, Authorization: `Bearer ${token}` },
  });
}

/** A sync call that must succeed. */
export async function sync<T>(
  api: TestApp,
  token: string,
  path: string,
  options: { since?: string; limit?: number } = {}
): Promise<SyncPageBody<T>> {
  const response = await getChanges(api, token, path, options);
  expect(response.status).toBe(200);
  return (await response.json()) as SyncPageBody<T>;
}

/**
 * A cursor nobody was issued: the right stream, rewound to 1970. The cursor
 * is unsigned, so the server must not trust its position.
 */
export const rewoundCursor = (stream: string): string =>
  Buffer.from(
    JSON.stringify({
      v: 1,
      s: stream,
      t: "1970-01-01T00:00:00.000Z",
      id: "00000000-0000-0000-0000-000000000000",
    })
  ).toString("base64url");

/** Long enough for two database stamps to land in different milliseconds. */
export const tick = () => new Promise((resolve) => setTimeout(resolve, 10));
