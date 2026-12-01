/**
 * Leave, transfer ownership and remove member, with revocation (F02, W2-N4,
 * W2-N5, T10) on a real PostgreSQL.
 */
import WebSocket from "ws";
import { HintPublisher } from "../src/modules/realtime/application/hint-publisher.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
  type TestUser,
} from "./support/index.js";

type Frame = { event: string; data?: Record<string, string> };

describe("Family membership changes", () => {
  let api: TestApp;
  const sockets: WebSocket[] = [];

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    for (const ws of sockets) ws.close();
    await api?.close();
  });

  async function call(
    user: TestUser,
    method: string,
    path: string,
    body?: unknown
  ) {
    return fetch(`${api.url}/v1${path}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await loginAs(api.url, user)}`,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  async function arrange(extra = 0) {
    const owner = await createUser(api.prisma, { displayName: "Owner" });
    const bao = await createUser(api.prisma, { displayName: "Bao" });
    const others = await Promise.all(
      Array.from({ length: extra }, () => createUser(api.prisma))
    );
    const family = await createFamily(api.prisma, {
      owner,
      members: [bao, ...others],
    });
    const outsider = await createUser(api.prisma, { displayName: "Outsider" });
    await createFamily(api.prisma, { owner: outsider });
    return { owner, bao, others, outsider, familyId: family.id };
  }

  const activeRoles = async (familyId: string) =>
    Object.fromEntries(
      (
        await api.prisma.familyMember.findMany({
          where: { family_id: familyId, status: "ACTIVE" },
        })
      ).map(({ user_id, role }) => [user_id, role])
    );

  /** Opens a socket and resolves once the server says its rooms are ready. */
  async function connect(user: TestUser) {
    const ws = new WebSocket(`${api.url.replace(/^http/, "ws")}/v1/realtime`, {
      headers: { Authorization: `Bearer ${await loginAs(api.url, user)}` },
    });
    sockets.push(ws);
    const frames: Frame[] = [];
    const waiters: ((frame: Frame) => void)[] = [];
    ws.on("message", (raw) => {
      const frame = JSON.parse(raw.toString()) as Frame;
      const waiter = waiters.shift();
      if (waiter) waiter(frame);
      else frames.push(frame);
    });
    const next = () =>
      new Promise<Frame>((resolve) => {
        const frame = frames.shift();
        if (frame) resolve(frame);
        else waiters.push(resolve);
      });
    expect(await next()).toEqual({ event: "ready" });
    return next;
  }

  /** An open invite row; seeded directly, so a non-Owner creator is possible. */
  async function seedInvite(familyId: string, createdBy: string) {
    const invite = await api.prisma.familyInvite.create({
      data: {
        family_id: familyId,
        created_by: createdBy,
        token_hash: crypto.randomUUID(),
        expires_at: new Date(Date.now() + 60 * 60_000),
      },
    });
    return invite.id;
  }

  const revokedAt = async (inviteId: string) =>
    (
      await api.prisma.familyInvite.findUniqueOrThrow({
        where: { id: inviteId },
      })
    ).revoked_at;

  describe("POST /families/:id/leave", () => {
    it("lets a Member leave, after which the Family is hidden from them", async () => {
      const { owner, bao, familyId } = await arrange();
      expect(
        (await call(bao, "POST", `/families/${familyId}/leave`)).status
      ).toBe(204);
      await expectOutsider404(await call(bao, "GET", `/families/${familyId}`));
      await expectOutsider404(
        await call(bao, "POST", `/families/${familyId}/leave`)
      );
      expect(await activeRoles(familyId)).toEqual({ [owner.id]: "OWNER" });
    });

    it("refuses an Owner with other members (409), and dissolves the Family when the Owner is last", async () => {
      const { owner, bao, familyId } = await arrange();
      const refused = await call(owner, "POST", `/families/${familyId}/leave`);
      expect(refused.status).toBe(409);
      expect(await refused.json()).toEqual({
        code: "OWNER_TRANSFER_REQUIRED",
        message: "Transfer ownership before leaving the family",
      });

      await call(bao, "POST", `/families/${familyId}/leave`);
      expect(
        (await call(owner, "POST", `/families/${familyId}/leave`)).status
      ).toBe(204);
      expect(await activeRoles(familyId)).toEqual({});
      await expectOutsider404(
        await call(owner, "GET", `/families/${familyId}`)
      );
    });

    it("revokes the open invites of a dissolved Family", async () => {
      const { owner, bao, familyId } = await arrange();
      const created = await call(
        owner,
        "POST",
        `/families/${familyId}/invites`
      );
      expect(created.status).toBe(201);
      await call(bao, "POST", `/families/${familyId}/leave`);
      expect(
        (await call(owner, "POST", `/families/${familyId}/leave`)).status
      ).toBe(204);
      const open = await api.prisma.familyInvite.count({
        where: { family_id: familyId, used_at: null, revoked_at: null },
      });
      expect(open).toBe(0);
    });

    it("revokes the invites created by the member who leaves, and only those", async () => {
      // Security review: an invite carries its creator's authority, so it
      // ends with their membership. Claim answers 410 INVITE_UNAVAILABLE.
      const { owner, bao, familyId } = await arrange();
      const baos = await seedInvite(familyId, bao.id);
      const owners = await seedInvite(familyId, owner.id);
      expect(
        (await call(bao, "POST", `/families/${familyId}/leave`)).status
      ).toBe(204);
      expect(await revokedAt(baos)).not.toBeNull();
      expect(await revokedAt(owners)).toBeNull();
    });

    it("hides the Family from an outsider (404)", async () => {
      const { outsider, familyId } = await arrange();
      await expectOutsider404(
        await call(outsider, "POST", `/families/${familyId}/leave`)
      );
    });
  });

  describe("POST /families/:id/transfer-ownership", () => {
    it("swaps the roles so the Family keeps exactly one Owner", async () => {
      const { owner, bao, familyId } = await arrange();
      const response = await call(
        owner,
        "POST",
        `/families/${familyId}/transfer-ownership`,
        { userId: bao.id }
      );
      expect(response.status).toBe(204);
      expect(await activeRoles(familyId)).toEqual({
        [owner.id]: "MEMBER",
        [bao.id]: "OWNER",
      });
      // The old Owner is a Member now and can leave.
      expect(
        (await call(owner, "POST", `/families/${familyId}/leave`)).status
      ).toBe(204);
    });

    it("answers 403 to a Member, 404 to an outsider or for an inactive target, 400 for self", async () => {
      const { owner, bao, outsider, familyId } = await arrange();
      const path = `/families/${familyId}/transfer-ownership`;
      expect((await call(bao, "POST", path, { userId: owner.id })).status).toBe(
        403
      );
      await expectOutsider404(
        await call(outsider, "POST", path, { userId: bao.id })
      );
      await expectOutsider404(
        await call(owner, "POST", path, { userId: outsider.id })
      );
      expect(
        (await call(owner, "POST", path, { userId: owner.id })).status
      ).toBe(400);
      expect((await call(owner, "POST", path, { userId: "nope" })).status).toBe(
        400
      );
      expect(await activeRoles(familyId)).toEqual({
        [owner.id]: "OWNER",
        [bao.id]: "MEMBER",
      });
    });

    it("revokes the old Owner's open invites in the same transaction", async () => {
      const { owner, bao, familyId } = await arrange();
      const created = await call(
        owner,
        "POST",
        `/families/${familyId}/invites`
      );
      expect(created.status).toBe(201);
      expect(
        (
          await call(
            owner,
            "POST",
            `/families/${familyId}/transfer-ownership`,
            {
              userId: bao.id,
            }
          )
        ).status
      ).toBe(204);
      const open = await api.prisma.familyInvite.count({
        where: { family_id: familyId, used_at: null, revoked_at: null },
      });
      expect(open).toBe(0);
    });

    it("lets only one of two concurrent transfers win", async () => {
      for (let round = 0; round < 5; round++) {
        const { owner, bao, others, familyId } = await arrange(1);
        const path = `/families/${familyId}/transfer-ownership`;
        const statuses = await Promise.all(
          [bao, others[0]!].map(
            async (target) =>
              (await call(owner, "POST", path, { userId: target.id })).status
          )
        );
        expect(statuses.sort()).toEqual([204, 403]);
        const roles = Object.values(await activeRoles(familyId));
        expect(roles.filter((role) => role === "OWNER")).toHaveLength(1);
      }
    });
  });

  describe("DELETE /families/:id/members/:userId (T10)", () => {
    it("answers 403 to a Member, 404 to an outsider or for a missing target, 400 for self", async () => {
      const { owner, bao, others, outsider, familyId } = await arrange(1);
      const path = (id: string) => `/families/${familyId}/members/${id}`;
      expect((await call(bao, "DELETE", path(others[0]!.id))).status).toBe(403);
      await expectOutsider404(await call(outsider, "DELETE", path(bao.id)));
      await expectOutsider404(await call(owner, "DELETE", path(outsider.id)));
      expect((await call(owner, "DELETE", path(owner.id))).status).toBe(400);
      expect(Object.keys(await activeRoles(familyId))).toHaveLength(3);
    });

    it("revokes the removed member's shares, recipients, conversations and sockets at once", async () => {
      const { owner, bao, familyId } = await arrange();
      // Bao shares with the family; the Owner shares with Bao only.
      const expiry = new Date(Date.now() + 3_600_000).toISOString();
      const baoShare = (await (
        await call(bao, "POST", "/shares", {
          familyId,
          expiry,
          commandId: crypto.randomUUID(),
        })
      ).json()) as { id: string };
      const ownerShare = (await (
        await call(owner, "POST", "/shares", {
          familyId,
          expiry,
          commandId: crypto.randomUUID(),
          recipients: [bao.id],
        })
      ).json()) as { id: string };
      const dm = (await (
        await call(
          owner,
          "POST",
          `/families/${familyId}/conversations/direct`,
          { userId: bao.id }
        )
      ).json()) as { id: string };
      const notification = await api.prisma.notification.create({
        data: {
          recipient_id: bao.id,
          family_id: familyId,
          event_type: "MEMBER_JOINED",
          entity_type: "PROFILE",
          entity_id: owner.id,
          actor_id: owner.id,
          latest_at: new Date(),
        },
      });
      const baoSocket = await connect(bao);
      const ownerSocket = await connect(owner);

      const removed = await call(
        owner,
        "DELETE",
        `/families/${familyId}/members/${bao.id}`
      );
      expect(removed.status).toBe(204);

      // Same transaction: share stopped, recipient row gone, DM left.
      expect(
        await api.prisma.locationShare.findUniqueOrThrow({
          where: { id: baoShare.id },
        })
      ).toMatchObject({ state: "STOPPED", revoked_at: expect.any(Date) });
      expect(
        await api.prisma.locationShareRecipient.count({
          where: { share_id: ownerShare.id },
        })
      ).toBe(0);
      expect(
        await api.prisma.conversationMember.findUniqueOrThrow({
          where: {
            conversation_id_user_id: {
              conversation_id: dm.id,
              user_id: bao.id,
            },
          },
        })
      ).toMatchObject({ left_at: expect.any(Date) });

      // The removed member reaches nothing in the Family any more.
      for (const [method, path] of [
        ["GET", `/families/${familyId}`],
        ["GET", `/families/${familyId}/members`],
        ["GET", `/families/${familyId}/locations`],
        ["GET", `/families/${familyId}/conversations/group`],
        ["GET", `/conversations/${dm.id}/messages`],
        ["POST", `/notifications/${notification.id}/read`],
      ] as const) {
        await expectOutsider404(await call(bao, method, path));
      }
      const inbox = (await (
        await call(bao, "GET", "/notifications")
      ).json()) as { items: unknown[] };
      expect(inbox.items).toEqual([]);
      // The old share id cannot be reused to upload a location.
      const upload = await call(bao, "PUT", `/shares/${baoShare.id}/location`, {
        sampleId: crypto.randomUUID(),
        seq: 0,
        lat: 10.762622,
        lon: 106.660172,
        accuracy: 12,
        capturedAt: new Date().toISOString(),
      });
      expect(upload.status).toBe(410);
      expect(await api.prisma.locationSample.count()).toBe(0);
      // The family no longer sees Bao live.
      const seen = (await (
        await call(owner, "GET", `/families/${familyId}/locations`)
      ).json()) as { members: { userId: string }[] };
      expect(seen.members.map(({ userId }) => userId)).not.toContain(bao.id);

      // The socket left the family room: a family hint reaches the Owner only.
      const publisher = api.app.get(HintPublisher);
      const momentId = crypto.randomUUID();
      publisher.publishToFamily(familyId, {
        type: "moment.created",
        familyId,
        momentId,
        occurredAt: new Date(),
      });
      expect((await ownerSocket()).data).toMatchObject({ momentId });
      const notificationId = crypto.randomUUID();
      publisher.publishToProfiles([bao.id], {
        type: "notification.created",
        notificationId,
        occurredAt: new Date(),
      });
      expect((await baoSocket()).data).toMatchObject({ notificationId });

      // Removing again finds no active member.
      await expectOutsider404(
        await call(owner, "DELETE", `/families/${familyId}/members/${bao.id}`)
      );
    });

    it("stops the shares of a member who leaves too (SEC-09)", async () => {
      const { bao, familyId } = await arrange();
      const share = (await (
        await call(bao, "POST", "/shares", {
          familyId,
          expiry: new Date(Date.now() + 3_600_000).toISOString(),
          commandId: crypto.randomUUID(),
        })
      ).json()) as { id: string };
      await call(bao, "POST", `/families/${familyId}/leave`);
      expect(
        await api.prisma.locationShare.findUniqueOrThrow({
          where: { id: share.id },
        })
      ).toMatchObject({ state: "STOPPED" });
    });

    it("keeps exactly one Owner when the Owner transfers and removes at the same time", async () => {
      for (let round = 0; round < 5; round++) {
        const { owner, bao, others, familyId } = await arrange(1);
        const [transfer, remove] = await Promise.all([
          call(owner, "POST", `/families/${familyId}/transfer-ownership`, {
            userId: bao.id,
          }),
          call(
            owner,
            "DELETE",
            `/families/${familyId}/members/${others[0]!.id}`
          ),
        ]);
        expect(transfer.status).toBe(204);
        // The removal ran first (204) or found the caller no longer Owner (403).
        expect([204, 403]).toContain(remove.status);
        const roles = await activeRoles(familyId);
        expect(roles[bao.id]).toBe("OWNER");
        expect(
          Object.values(roles).filter((role) => role === "OWNER")
        ).toHaveLength(1);
        expect(others[0]!.id in roles).toBe(remove.status === 403);
      }
    });
  });
});
