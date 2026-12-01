/**
 * Section 12.2 lines that no other suite proved yet (W3-B8).
 * The map from every checklist line to its tests is
 * docs/testing/security-checklist.md.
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

describe("Security checklist (Section 12.2)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    await api?.close();
  });

  function send(method: string, path: string, token: string, body?: unknown) {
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

  function sample(seq: number) {
    return {
      sampleId: crypto.randomUUID(),
      seq,
      lat: 10.762622,
      lon: 106.660172,
      accuracy: 12,
      capturedAt: new Date().toISOString(),
    };
  }

  async function arrangeFamily() {
    const owner = await createUser(api.prisma, { displayName: "Owner" });
    const member = await createUser(api.prisma, { displayName: "Member" });
    const family = await createFamily(api.prisma, { owner, members: [member] });
    return {
      owner,
      member,
      familyId: family.id,
      ownerToken: await loginAs(api.url, owner),
      memberToken: await loginAs(api.url, member),
    };
  }

  async function startShare(token: string, body: Record<string, unknown>) {
    const response = await send("POST", "/v1/shares", token, {
      expiry: new Date(Date.now() + 3_600_000).toISOString(),
      commandId: crypto.randomUUID(),
      ...body,
    });
    expect(response.status).toBe(201);
    return (await response.json()) as { id: string; ownerUserId: string };
  }

  describe("SEC-07: a Member cannot forge the owner of a location share", () => {
    it("starts the share for the caller even if the body names another owner", async () => {
      const { familyId, member, owner, ownerToken } = await arrangeFamily();
      const share = await startShare(ownerToken, {
        familyId,
        ownerUserId: member.id,
        owner_user_id: member.id,
      });
      expect(share.ownerUserId).toBe(owner.id);
      const stored = await api.prisma.locationShare.findUniqueOrThrow({
        where: { id: share.id },
        select: { owner_user_id: true },
      });
      expect(stored.owner_user_id).toBe(owner.id);
    });

    it("refuses a sample sent to another Member's share", async () => {
      const { familyId, ownerToken, memberToken } = await arrangeFamily();
      const share = await startShare(ownerToken, { familyId });
      const path = `/v1/shares/${share.id}/location`;
      await expectOutsider404(await send("PUT", path, memberToken, sample(0)));
      expect(
        await api.prisma.locationSample.count({ where: { share_id: share.id } })
      ).toBe(0);
    });
  });

  describe("SEC-09: a revoked member cannot read new locations", () => {
    it("hides the family's locations once the membership is revoked, share id or not", async () => {
      const { familyId, member, ownerToken, memberToken } =
        await arrangeFamily();
      const ownShare = await startShare(memberToken, { familyId });
      const ownerShare = await startShare(ownerToken, { familyId });
      const locations = `/v1/families/${familyId}/locations`;
      const before = await send("GET", locations, memberToken);
      expect(before.status).toBe(200);

      await api.prisma.familyMember.update({
        where: {
          family_id_user_id: { family_id: familyId, user_id: member.id },
        },
        data: { status: "INACTIVE" },
      });
      const sent = await send(
        "PUT",
        `/v1/shares/${ownerShare.id}/location`,
        ownerToken,
        sample(0)
      );
      expect(sent.status).toBe(204);

      // Same access JWT, and the old share id still in hand: the family's
      // locations stay hidden. (No route reads a share by its id.)
      await expectOutsider404(await send("GET", locations, memberToken));
      expect(ownShare.ownerUserId).toBe(member.id);
      const ownerView = await send("GET", locations, ownerToken);
      expect(ownerView.status).toBe(200);
    });

    // Known gap, pending the revocation flow (#30, W2-N5): the old share stays
    // ACTIVE, so the ex-member's uploads are still shown to the family. This
    // runs as `it.failing`; once it goes red, the gap is fixed: make it `it`.
    it.failing(
      "ends a revoked member's share so the family stops seeing it",
      async () => {
        const { familyId, member, ownerToken, memberToken } =
          await arrangeFamily();
        const ownShare = await startShare(memberToken, { familyId });
        await api.prisma.familyMember.update({
          where: {
            family_id_user_id: { family_id: familyId, user_id: member.id },
          },
          data: { status: "INACTIVE" },
        });
        const path = `/v1/shares/${ownShare.id}/location`;
        await send("PUT", path, memberToken, sample(0));
        const view = await send(
          "GET",
          `/v1/families/${familyId}/locations`,
          ownerToken
        );
        const { members } = (await view.json()) as {
          members: { userId: string }[];
        };
        expect(members.map(({ userId }) => userId)).not.toContain(member.id);
      }
    );
  });
});
