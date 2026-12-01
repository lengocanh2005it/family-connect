/**
 * SEC-09 (Section 12.2): `GET /v1/families/:id/locations` shows only shares
 * whose owner is still an ACTIVE member of that Family. A share left behind by
 * a member who has left or been removed must not leak their location.
 */
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  type TestApp,
  type TestFamily,
  type TestUser,
} from "./support/index.js";

describe("Family locations read hides shares of inactive members (SEC-09)", () => {
  let testApp: TestApp;
  let owner: TestUser;
  let member: TestUser;
  let family: TestFamily;

  beforeAll(async () => {
    testApp = await startTestApp();
  });

  afterAll(async () => {
    await testApp.close();
  });

  beforeEach(async () => {
    owner = await createUser(testApp.prisma, { displayName: "Owner" });
    member = await createUser(testApp.prisma, { displayName: "Member" });
    family = await createFamily(testApp.prisma, {
      owner,
      members: [member],
    });
  });

  async function startShare(user: TestUser): Promise<string> {
    const token = await loginAs(testApp.url, user);
    const response = await fetch(`${testApp.url}/v1/shares`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        familyId: family.id,
        expiry: new Date(Date.now() + 3_600_000).toISOString(),
        commandId: crypto.randomUUID(),
      }),
    });
    expect(response.status).toBe(201);
    return ((await response.json()) as { id: string }).id;
  }

  async function sharingUserIds(viewer: TestUser): Promise<string[]> {
    const token = await loginAs(testApp.url, viewer);
    const response = await fetch(
      `${testApp.url}/v1/families/${family.id}/locations`,
      { headers: { ...clientHeaders, Authorization: `Bearer ${token}` } }
    );
    expect(response.status).toBe(200);
    const body = (await response.json()) as { members: { userId: string }[] };
    return body.members.map((row) => row.userId);
  }

  it("shows an active member's share to the family (control)", async () => {
    await startShare(member);

    expect(await sharingUserIds(owner)).toEqual([member.id]);
  });

  it("hides the share of a member whose membership is no longer ACTIVE", async () => {
    await startShare(member);
    await testApp.prisma.familyMember.update({
      where: {
        family_id_user_id: { family_id: family.id, user_id: member.id },
      },
      data: { status: "INACTIVE" },
    });

    expect(await sharingUserIds(owner)).toEqual([]);
  });

  it("keeps the shares of other active members visible", async () => {
    await startShare(owner);
    await startShare(member);
    await testApp.prisma.familyMember.update({
      where: {
        family_id_user_id: { family_id: family.id, user_id: member.id },
      },
      data: { status: "INACTIVE" },
    });

    const third = await createUser(testApp.prisma, { displayName: "Third" });
    await testApp.prisma.familyMember.create({
      data: { family_id: family.id, user_id: third.id, role: "MEMBER" },
    });

    expect(await sharingUserIds(third)).toEqual([owner.id]);
  });
});
