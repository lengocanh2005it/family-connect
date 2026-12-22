/**
 * Idempotency audit (W3-B5, T13). One test per create endpoint whose
 * same-key-twice case was not covered elsewhere. The table of every create
 * endpoint, its key and the test that covers it is
 * `docs/contracts/idempotency.md`.
 */
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

describe("Idempotency audit (W3-B5)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp({ env: { RATE_LIMIT_LOGIN_IP: "1000/60" } });
  });

  afterAll(async () => {
    await api?.close();
  });

  function post(token: string, path: string, body: unknown) {
    return fetch(`${api.url}/v1${path}`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(body),
    });
  }

  async function ownerWithFamily() {
    const owner = await createUser(api.prisma, { displayName: "Owner A" });
    const family = await createFamily(api.prisma, { owner });
    return { owner, family, token: await loginAs(api.url, owner) };
  }

  function shareCommand(familyId: string) {
    return {
      familyId,
      expiry: new Date(Date.now() + 30 * 60_000).toISOString(),
      commandId: crypto.randomUUID(),
    };
  }

  describe("POST /v1/shares (commandId)", () => {
    it("stores one share for the same commandId sent twice", async () => {
      const { owner, family, token } = await ownerWithFamily();
      const command = shareCommand(family.id);

      const first = await post(token, "/shares", command);
      const second = await post(token, "/shares", command);

      expect([first.status, second.status]).toEqual([201, 201]);
      const [a, b] = (await Promise.all([first.json(), second.json()])) as {
        id: string;
      }[];
      expect(b.id).toBe(a.id);
      expect(
        await api.prisma.locationShare.count({
          where: { owner_user_id: owner.id },
        })
      ).toBe(1);
    });

    it("stores one share when the same commandId races", async () => {
      const { owner, family, token } = await ownerWithFamily();
      const command = shareCommand(family.id);

      const responses = await Promise.all(
        Array.from({ length: 4 }, () => post(token, "/shares", command))
      );

      expect(responses.map((r) => r.status)).toEqual([201, 201, 201, 201]);
      const ids = await Promise.all(
        responses.map(async (r) => ((await r.json()) as { id: string }).id)
      );
      expect(new Set(ids).size).toBe(1);
      expect(
        await api.prisma.locationShare.count({
          where: { owner_user_id: owner.id },
        })
      ).toBe(1);
    });

    it("hides another user's commandId behind the outsider 404", async () => {
      const a = await ownerWithFamily();
      const b = await ownerWithFamily();
      const command = shareCommand(a.family.id);
      expect((await post(a.token, "/shares", command)).status).toBe(201);

      const reused = await post(b.token, "/shares", {
        ...shareCommand(b.family.id),
        commandId: command.commandId,
      });

      await expectOutsider404(reused);
      expect(
        await api.prisma.locationShare.count({
          where: { owner_user_id: b.owner.id },
        })
      ).toBe(0);
    });

    it("writes the owner-scoped key alongside the legacy global key", async () => {
      const { family, token } = await ownerWithFamily();
      const command = shareCommand(family.id);

      const created = await post(token, "/shares", command);
      expect(created.status).toBe(201);
      const body = (await created.json()) as { id: string };

      const rows = await api.prisma.$queryRaw<
        { command_id: string; owner_command_id: string | null }[]
      >`
        SELECT command_id, owner_command_id
        FROM location_shares
        WHERE id = ${body.id}::uuid
      `;
      expect(rows).toEqual([
        { command_id: command.commandId, owner_command_id: command.commandId },
      ]);
    });

    it("keeps the previous server insert and lookup shape usable on the migrated database", async () => {
      const a = await ownerWithFamily();
      const b = await ownerWithFamily();
      const commandId = crypto.randomUUID();
      const expiresAt = new Date(Date.now() + 3_600_000);

      // The previous server does not know the owner-scoped column: it writes
      // only the global key (owner_command_id stays null) and reads back by it.
      const legacyInsert = (ownerId: string, familyId: string) =>
        api.prisma.locationShare.create({
          data: {
            family_id: familyId,
            owner_user_id: ownerId,
            command_id: commandId,
            owner_command_id: null,
            expires_at: expiresAt,
          },
        });
      const legacy = await legacyInsert(a.owner.id, a.family.id);
      expect(
        await api.prisma.locationShare.findUnique({
          where: { command_id: commandId },
        })
      ).toMatchObject({ id: legacy.id, command_id: commandId });

      // The legacy global unique index still rejects a cross-owner duplicate,
      // so the previous server's conflict handling keeps working unchanged.
      await expect(legacyInsert(b.owner.id, b.family.id)).rejects.toMatchObject(
        { code: "P2002" }
      );
    });
  });

  describe("POST /v1/families/:id/moments (requestId)", () => {
    it("stores one Moment when the same requestId races", async () => {
      const { owner, family, token } = await ownerWithFamily();
      const command = { requestId: crypto.randomUUID(), caption: "Picnic" };

      const responses = await Promise.all(
        Array.from({ length: 4 }, () =>
          post(token, `/families/${family.id}/moments`, command)
        )
      );

      // The winner gets 201, every retry 200 with the same Moment.
      expect(responses.map((r) => r.status).sort()).toEqual([
        200, 200, 200, 201,
      ]);
      const ids = await Promise.all(
        responses.map(async (r) => ((await r.json()) as { id: string }).id)
      );
      expect(new Set(ids).size).toBe(1);
      expect(
        await api.prisma.moment.count({ where: { author_id: owner.id } })
      ).toBe(1);
    });
  });

  describe("POST /v1/families/:id/places (name and position in its audience)", () => {
    it("stores one Saved Place when the same place is sent twice at once", async () => {
      const { family, token } = await ownerWithFamily();
      const place = {
        name: "Synthetic school",
        lat: 0,
        lon: 0,
        radius: 100,
        visibility: "SHARED",
      };

      const responses = await Promise.all(
        Array.from({ length: 4 }, () =>
          post(token, `/families/${family.id}/places`, place)
        )
      );

      // No natural key to replay: the winner gets 201, every retry the 409
      // that a duplicate name in the same audience gets.
      expect(responses.map((r) => r.status).sort()).toEqual([
        201, 409, 409, 409,
      ]);
      expect(
        await api.prisma.savedPlace.count({ where: { family_id: family.id } })
      ).toBe(1);
    });
  });

  describe("POST /v1/families/:id/checkins (requestId)", () => {
    async function checkinFixture() {
      const { family, token } = await ownerWithFamily();
      const path = `/families/${family.id}`;
      const place = {
        lat: 0,
        lon: 0,
        radius: 100,
        visibility: "SHARED",
      };
      const createPlace = async (name: string) => {
        const response = await post(token, `${path}/places`, {
          ...place,
          name,
        });
        expect(response.status).toBe(201);
        return ((await response.json()) as { id: string }).id;
      };
      const placeId = await createPlace("Synthetic home");
      const otherPlaceId = await createPlace("Synthetic school");
      const body = {
        requestId: crypto.randomUUID(),
        placeId,
        type: "IN",
        source: "MANUAL",
      };
      const send = (command: typeof body) =>
        post(token, `${path}/checkins`, command);
      return { body, otherPlaceId, send };
    }

    it("returns the original check-in for the same requestId, placeId and type", async () => {
      const { body, send } = await checkinFixture();
      const first = await send(body);
      const replay = await send(body);

      expect([first.status, replay.status]).toEqual([201, 200]);
      expect(await replay.json()).toEqual(await first.json());
      expect(await api.prisma.checkin.count()).toBe(1);
    });

    it.each(["placeId", "type"] as const)(
      "rejects reusing a check-in requestId with a different %s",
      async (field) => {
        const { body, otherPlaceId, send } = await checkinFixture();
        const first = await send(body);
        expect(first.status).toBe(201);

        const conflict = await send({
          ...body,
          [field]: field === "placeId" ? otherPlaceId : "OUT",
        });
        expect(conflict.status).toBe(409);
        expect(await conflict.json()).toMatchObject({
          code: "REQUEST_ID_CONFLICT",
        });
        expect(await api.prisma.checkin.count()).toBe(1);
        const replay = await send(body);
        expect(replay.status).toBe(200);
        expect(await replay.json()).toEqual(await first.json());
      }
    );
  });
});
