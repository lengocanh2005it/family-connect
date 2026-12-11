import { NotificationPort } from "../src/modules/notifications/application/notification.port.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

type Page = {
  items: Array<Record<string, unknown> & { id: string }>;
  nextCursor: string | null;
};

describe("Notifications inbox (W3-B1, F19)", () => {
  let api: TestApp;
  let port: NotificationPort;

  beforeAll(async () => {
    api = await startTestApp({ env: { RATE_LIMIT_LOGIN_IP: "100/60" } });
    port = api.app.get(NotificationPort);
  });

  afterAll(() => api?.close(), 15_000);

  async function call(
    token: string,
    method: string,
    path: string
  ): Promise<Response> {
    return fetch(`${api.url}/v1/notifications${path}`, {
      method,
      headers: { ...clientHeaders, Authorization: `Bearer ${token}` },
    });
  }

  const list = async (token: string, query = "") =>
    (await (await call(token, "GET", query)).json()) as Page;
  const unread = async (token: string) =>
    (
      (await (await call(token, "GET", "/unread-count")).json()) as {
        count: number;
      }
    ).count;

  async function arrange() {
    const anh = await createUser(api.prisma, { displayName: "Anh" });
    const bao = await createUser(api.prisma, { displayName: "Bao" });
    const cuong = await createUser(api.prisma, { displayName: "Cuong" });
    const family = await createFamily(api.prisma, {
      owner: anh,
      members: [bao, cuong],
    });
    const outsider = await createUser(api.prisma, { displayName: "Outsider" });
    await createFamily(api.prisma, { owner: outsider });
    const conversation = await api.prisma.conversation.create({
      data: { family_id: family.id, type: "GROUP", group_family_id: family.id },
    });
    return {
      anh,
      bao,
      family,
      conversation,
      anhToken: await loginAs(api.url, anh),
      cuongToken: await loginAs(api.url, cuong),
      outsiderToken: await loginAs(api.url, outsider),
      groupMessage: (occurredAt: Date) =>
        port.notify({
          type: "GROUP_MESSAGES",
          familyId: family.id,
          actorId: bao.id,
          entityId: conversation.id,
          occurredAt,
        }),
    };
  }

  it("collapses five group messages into one row with a count and the latest time", async () => {
    const { anhToken, groupMessage, bao, conversation, family } =
      await arrange();
    const start = Date.parse("2026-12-08T08:00:00Z");
    for (let i = 0; i < 5; i++) await groupMessage(new Date(start + i * 1000));

    const page = await list(anhToken);
    expect(page).toEqual({
      items: [
        {
          id: expect.any(String),
          familyId: family.id,
          type: "GROUP_MESSAGES",
          entityType: "CONVERSATION",
          entityId: conversation.id,
          parentId: null,
          actorId: bao.id,
          actorDisplayName: "Bao",
          count: 5,
          latestAt: "2026-12-08T08:00:04.000Z",
          readAt: null,
          createdAt: expect.any(String),
        },
      ],
      nextCursor: null,
    });
    expect(await unread(anhToken)).toBe(1);
  });

  it("opening the chat marks the row read and the next message starts a new row", async () => {
    const { anh, anhToken, groupMessage, conversation } = await arrange();
    await groupMessage(new Date("2026-12-08T08:00:00Z"));
    await groupMessage(new Date("2026-12-08T08:00:01Z"));

    await port.conversationRead(anh.id, conversation.id);
    expect(await unread(anhToken)).toBe(0);

    await groupMessage(new Date("2026-12-08T08:00:02Z"));
    const { items } = await list(anhToken);
    expect(items.map((i) => [i.count, i.readAt === null])).toEqual([
      [1, true],
      [2, false],
    ]);
  });

  it("pages with an opaque cursor", async () => {
    const { anhToken, family, bao } = await arrange();
    for (let i = 0; i < 3; i++)
      await port.notify({
        type: "CHECKIN_CREATED",
        familyId: family.id,
        actorId: bao.id,
        entityId: crypto.randomUUID(),
        occurredAt: new Date(Date.parse("2026-12-08T08:00:00Z") + i * 1000),
      });

    const first = await list(anhToken, "?limit=2");
    expect(first.items).toHaveLength(2);
    const second = await list(anhToken, `?limit=2&cursor=${first.nextCursor!}`);
    expect(second).toEqual({ items: [expect.any(Object)], nextCursor: null });
    expect(
      new Set([...first.items, ...second.items].map((i) => i.id)).size
    ).toBe(3);

    expect((await call(anhToken, "GET", "?cursor=bogus")).status).toBe(400);
    expect((await call(anhToken, "GET", "?limit=51")).status).toBe(400);
  });

  it("marks one row or every row read", async () => {
    const { anhToken, groupMessage, family, bao } = await arrange();
    await groupMessage(new Date("2026-12-08T08:00:00Z"));
    await port.notify({
      type: "MEMBER_JOINED",
      familyId: family.id,
      actorId: bao.id,
      entityId: bao.id,
    });
    const [newest] = (await list(anhToken)).items;

    expect((await call(anhToken, "POST", `/${newest.id}/read`)).status).toBe(
      204
    );
    expect((await call(anhToken, "POST", `/${newest.id}/read`)).status).toBe(
      204
    );
    expect(await unread(anhToken)).toBe(1);

    expect((await call(anhToken, "POST", "/read-all")).status).toBe(204);
    expect(await unread(anhToken)).toBe(0);
    expect((await call(anhToken, "POST", "/not-a-uuid/read")).status).toBe(400);
  });

  it("hides a notification from every other user with the outsider 404", async () => {
    const { anhToken, outsiderToken, groupMessage } = await arrange();
    await groupMessage(new Date("2026-12-08T08:00:00Z"));
    const [row] = (await list(anhToken)).items;

    await expectOutsider404(
      await call(outsiderToken, "POST", `/${row.id}/read`)
    );
    expect(await list(outsiderToken)).toEqual({ items: [], nextCursor: null });
    expect(await unread(outsiderToken)).toBe(0);
    await call(outsiderToken, "POST", "/read-all");
    expect(await unread(anhToken)).toBe(1);
  });

  it("hides a notification from another member of the same family", async () => {
    const { anhToken, cuongToken, groupMessage } = await arrange();
    await groupMessage(new Date("2026-12-08T08:00:00Z"));
    const [anhs] = (await list(anhToken)).items;
    const [cuongs] = (await list(cuongToken)).items;
    expect(cuongs.id).not.toBe(anhs.id);

    await expectOutsider404(await call(cuongToken, "POST", `/${anhs.id}/read`));
    expect((await list(cuongToken)).items.map((i) => i.id)).toEqual([
      cuongs.id,
    ]);
    await call(cuongToken, "POST", "/read-all");
    expect(await unread(cuongToken)).toBe(0);
    expect(await unread(anhToken)).toBe(1);
  });

  it("hides the rows of a family the caller has left", async () => {
    const { anh, anhToken, family, groupMessage } = await arrange();
    await groupMessage(new Date("2026-12-08T08:00:00Z"));
    const [row] = (await list(anhToken)).items;
    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: family.id, user_id: anh.id } },
      data: { status: "INACTIVE" },
    });

    expect(await list(anhToken)).toEqual({ items: [], nextCursor: null });
    expect(await unread(anhToken)).toBe(0);
    await expectOutsider404(await call(anhToken, "POST", `/${row.id}/read`));
  });
});
