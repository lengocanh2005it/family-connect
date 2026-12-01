import { SyncClock, SyncCursors } from "../../src/shared/sync-cursor.js";
import { createFamily, createUser, type TestUser } from "./fixtures.js";
import { loginAs } from "./http.js";
import { clientHeaders, startTestApp, type TestApp } from "./test-app.js";

export type SyncPageBody = {
  changes: { id?: string; userId?: string; body?: string }[];
  tombstones: { id: string; deletedAt: string }[];
  nextCursor: string;
  hasMore: boolean;
};

/** The app without the settle window, so a cursor stops at the last row sent. */
export const startSyncTestApp = () =>
  startTestApp({
    override: (builder) =>
      builder.overrideProvider(SyncCursors).useFactory({
        factory: (clock: SyncClock) =>
          new SyncCursors(process.env.JWT_SECRET as string, clock, 0),
        inject: [SyncClock],
      }),
  });

export function syncClient(api: TestApp) {
  const call = (token: string, path: string, method = "GET", body?: object) =>
    fetch(`${api.url}/v1${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body && { "Content-Type": "application/json" }),
      },
      body: body && JSON.stringify(body),
    });

  /** One sync call that must succeed. */
  async function sync(
    token: string,
    path: string,
    since?: string,
    limit = 100
  ) {
    const query = new URLSearchParams({ limit: String(limit) });
    if (since) query.set("since", since);
    const response = await call(token, `${path}?${query}`);
    expect(response.status).toBe(200);
    return (await response.json()) as SyncPageBody;
  }

  /** Alice (owner), Bob and Carol in one family; Mallory in another. */
  async function family() {
    const users = await Promise.all(
      ["Alice", "Bob", "Carol", "Mallory"].map((displayName) =>
        createUser(api.prisma, { displayName })
      )
    );
    const [alice, bob, carol, mallory] = users as [
      TestUser,
      TestUser,
      TestUser,
      TestUser,
    ];
    const home = await createFamily(api.prisma, {
      owner: alice,
      members: [bob, carol],
    });
    await createFamily(api.prisma, { owner: mallory });
    const [aliceToken, bobToken, carolToken, malloryToken] = (await Promise.all(
      users.map((user) => loginAs(api.url, user))
    )) as [string, string, string, string];
    return {
      alice,
      bob,
      carol,
      home,
      aliceToken,
      bobToken,
      carolToken,
      malloryToken,
    };
  }

  /** Removes the membership the way leave/kick will: status INACTIVE. */
  const deactivate = (familyId: string, user: TestUser) =>
    api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: user.id } },
      data: { status: "INACTIVE" },
    });

  return { call, sync, family, deactivate };
}
