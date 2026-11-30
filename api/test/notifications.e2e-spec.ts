import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { createApiDocument } from "../src/configure-swagger.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import {
  NotificationPort,
  NotifyCommand,
} from "../src/modules/notifications/application/notification.port.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

const SECRET = "w3-b1-test-secret-at-least-32-bytes";
const notFound = { code: "NOT_FOUND", message: "Not found" };

describe("Notifications API with PostgreSQL", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let port: NotificationPort;
  let url: string;
  const signer = new JwtService({ secret: SECRET });
  const previousSecret = process.env.JWT_SECRET;
  let ids: Record<"family" | "other" | "anh" | "bao" | "outsider", string>;
  const tokens: Record<string, string> = {};

  beforeAll(async () => {
    process.env.JWT_SECRET = SECRET;
    const module = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    useRealtimeAdapter(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
    prisma = app.get(PrismaService);
    port = app.get(NotificationPort);
  });

  afterAll(async () => {
    if (app) await app.close();
    if (previousSecret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previousSecret;
  });

  beforeEach(async () => {
    ids = {
      family: crypto.randomUUID(),
      other: crypto.randomUUID(),
      anh: crypto.randomUUID(),
      bao: crypto.randomUUID(),
      outsider: crypto.randomUUID(),
    };
    const people = [ids.anh, ids.bao, ids.outsider];
    await prisma.profile.createMany({
      data: people.map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: id === ids.bao ? "Bảo" : "E2E profile",
      })),
    });
    await prisma.family.createMany({
      data: [
        { id: ids.family, name: "Family" },
        { id: ids.other, name: "Other" },
      ],
    });
    await prisma.familyMember.createMany({
      data: [
        { family_id: ids.family, user_id: ids.anh, role: "OWNER" },
        { family_id: ids.family, user_id: ids.bao, role: "MEMBER" },
        { family_id: ids.other, user_id: ids.outsider, role: "OWNER" },
      ],
    });
    for (const id of people) {
      const session = await prisma.authSession.create({
        data: { profile_id: id, expires_at: new Date(Date.now() + 60_000) },
      });
      tokens[id] = await signer.signAsync(
        { sub: id, sid: session.id },
        { expiresIn: 60 }
      );
    }
  });

  afterEach(async () => {
    await prisma.family.deleteMany({
      where: { id: { in: [ids.family, ids.other] } },
    });
    await prisma.profile.deleteMany({
      where: { id: { in: [ids.anh, ids.bao, ids.outsider] } },
    });
  });

  function call(path: string, as: string, method = "GET") {
    return fetch(`${url}/v1/notifications${path}`, {
      method,
      headers: { Authorization: `Bearer ${tokens[as]}` },
    });
  }
  const inbox = async (as: string, query = "") =>
    (await (await call(query, as)).json()) as {
      items: Array<Record<string, unknown> & { id: string }>;
      nextCursor: string | null;
    };
  const unread = async (as: string) =>
    ((await (await call("/unread-count", as)).json()) as { count: number })
      .count;
  const notify = (command: Partial<NotifyCommand> = {}) =>
    port.notify({
      type: "CHECKIN_CREATED",
      familyId: ids.family,
      actorId: ids.bao,
      entityId: crypto.randomUUID(),
      ...command,
    });

  it("collapses five group messages into one row with a count", async () => {
    const conversation = crypto.randomUUID();
    for (let i = 0; i < 5; i++)
      await notify({ type: "GROUP_MESSAGES", entityId: conversation });

    const page = await inbox(ids.anh);
    expect(page).toEqual({
      items: [
        expect.objectContaining({
          familyId: ids.family,
          type: "GROUP_MESSAGES",
          entityType: "CONVERSATION",
          entityId: conversation,
          parentId: null,
          actorId: ids.bao,
          actorDisplayName: "Bảo",
          count: 5,
          readAt: null,
        }),
      ],
      nextCursor: null,
    });
    expect(await unread(ids.anh)).toBe(1);
    expect((await inbox(ids.bao)).items).toEqual([]);
  });

  it("opening the chat marks the row read and the next message starts a new row", async () => {
    const conversation = crypto.randomUUID();
    await notify({ type: "GROUP_MESSAGES", entityId: conversation });
    await notify({ type: "GROUP_MESSAGES", entityId: conversation });
    await port.conversationOpened(ids.anh, conversation);
    expect(await unread(ids.anh)).toBe(0);
    await notify({ type: "GROUP_MESSAGES", entityId: conversation });

    const { items } = await inbox(ids.anh);
    expect(items.map((i) => [i.count, i.readAt === null])).toEqual([
      [1, true],
      [2, false],
    ]);
  });

  it("pages newest first and rejects a forged cursor", async () => {
    for (let i = 0; i < 3; i++)
      await notify({ occurredAt: new Date(Date.UTC(2026, 11, 1, 8, i)) });

    const first = await inbox(ids.anh, "?limit=2");
    expect(first.items).toHaveLength(2);
    const second = await inbox(ids.anh, `?limit=2&cursor=${first.nextCursor}`);
    expect(second.nextCursor).toBeNull();
    expect([...first.items, ...second.items].map((i) => i.latestAt)).toEqual([
      "2026-12-01T08:02:00.000Z",
      "2026-12-01T08:01:00.000Z",
      "2026-12-01T08:00:00.000Z",
    ]);
    expect((await call("?cursor=forged", ids.anh)).status).toBe(400);
    expect((await call("?limit=0", ids.anh)).status).toBe(400);
  });

  it("marks one and all read", async () => {
    await notify();
    await notify();
    const [newest] = (await inbox(ids.anh)).items;
    expect((await call(`/${newest.id}/read`, ids.anh, "POST")).status).toBe(
      204
    );
    expect((await call(`/${newest.id}/read`, ids.anh, "POST")).status).toBe(
      204
    );
    expect(await unread(ids.anh)).toBe(1);
    expect((await call("/read-all", ids.anh, "POST")).status).toBe(204);
    expect(await unread(ids.anh)).toBe(0);
  });

  it("returns 404 when another user, in or outside the family, marks someone's notification", async () => {
    await notify();
    const [mine] = (await inbox(ids.anh)).items;
    for (const other of [ids.outsider, ids.bao]) {
      const response = await call(`/${mine.id}/read`, other, "POST");
      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(notFound);
      expect((await inbox(other)).items).toEqual([]);
    }
    expect((await call("/read-all", ids.outsider, "POST")).status).toBe(204);
    expect(await unread(ids.anh)).toBe(1);
  });

  it("hides notifications once the recipient left the family", async () => {
    await notify();
    const [mine] = (await inbox(ids.anh)).items;
    await prisma.familyMember.update({
      where: { family_id_user_id: { family_id: ids.family, user_id: ids.anh } },
      data: { status: "INACTIVE" },
    });
    expect((await inbox(ids.anh)).items).toEqual([]);
    expect(await unread(ids.anh)).toBe(0);
    expect((await call(`/${mine.id}/read`, ids.anh, "POST")).status).toBe(404);
  });

  it("skips a notification whose target was deleted", async () => {
    const moment = crypto.randomUUID();
    await notify({ type: "COMMENT_ADDED", parentId: moment });
    await port.entityDeleted(moment);
    expect((await inbox(ids.anh)).items).toEqual([]);
  });

  it("requires a token and documents every endpoint", async () => {
    const response = await fetch(`${url}/v1/notifications`);
    expect(response.status).toBe(401);
    const paths = createApiDocument(app).paths;
    expect(
      Object.keys(paths["/v1/notifications/{id}/read"]?.post?.responses ?? {})
    ).toEqual(expect.arrayContaining(["204", "400", "401", "404"]));
    for (const operation of [
      paths["/v1/notifications"]?.get,
      paths["/v1/notifications/unread-count"]?.get,
      paths["/v1/notifications/read-all"]?.post,
    ]) {
      expect(operation?.security).toEqual([{ bearer: [] }]);
      expect(operation?.responses).toHaveProperty("401");
    }
  });
});
