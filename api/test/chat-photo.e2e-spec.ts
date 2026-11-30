import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  uploadPhoto,
  type TestApp,
} from "./support/index.js";

// W3-B4 (API part, #42): a PHOTO message references media uploaded through
// the media module (#32); readers download it through GET /v1/media/:id.
describe("Photo messages (F18, W3-B4)", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    await api?.close();
  });

  const call = (token: string, path: string, body?: unknown) =>
    fetch(`${api.url}/v1${path}`, {
      method: body === undefined ? "GET" : "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  /** Alice and Bob share a family; Alice also owns a second one; Mallory has her own. */
  async function chatRoom() {
    const alice = await createUser(api.prisma, { displayName: "Alice" });
    const bob = await createUser(api.prisma, { displayName: "Bob" });
    const mallory = await createUser(api.prisma, { displayName: "Mallory" });
    const family = await createFamily(api.prisma, {
      owner: alice,
      members: [bob],
    });
    const aliceOther = await createFamily(api.prisma, { owner: alice });
    await createFamily(api.prisma, { owner: mallory });
    const aliceToken = await loginAs(api.url, alice);
    const group = (await (
      await call(aliceToken, `/families/${family.id}/conversations/group`)
    ).json()) as { id: string };
    return {
      alice,
      family,
      aliceOther,
      aliceToken,
      bobToken: await loginAs(api.url, bob),
      malloryToken: await loginAs(api.url, mallory),
      messages: `/conversations/${group.id}/messages`,
    };
  }

  async function upload(token: string, familyId: string): Promise<string> {
    const response = await uploadPhoto(api.url, token, familyId);
    expect(response.status).toBe(201);
    return ((await response.json()) as { id: string }).id;
  }

  const photoMessage = (
    mediaId: string,
    clientMessageId = crypto.randomUUID()
  ) => ({
    clientMessageId,
    type: "PHOTO",
    mediaId,
  });

  it("round trip: send a photo, read it in history, download it as another member", async () => {
    const { alice, family, aliceToken, bobToken, messages } = await chatRoom();
    const mediaId = await upload(aliceToken, family.id);
    const sent = photoMessage(mediaId);

    const response = await call(aliceToken, messages, sent);

    expect(response.status).toBe(201);
    const stored = (await response.json()) as { id: string };
    expect(stored).toMatchObject({
      senderId: alice.id,
      type: "PHOTO",
      mediaId,
      body: null,
      location: null,
    });

    // A retry with the same key returns the stored message.
    const retry = await call(aliceToken, messages, sent);
    expect(retry.status).toBe(201);
    expect(await retry.json()).toEqual(stored);

    const history = (await (await call(bobToken, messages)).json()) as {
      items: { id: string; type: string; mediaId: string | null }[];
    };
    expect(history.items).toEqual([
      expect.objectContaining({ id: stored.id, type: "PHOTO", mediaId }),
    ]);

    const download = await call(bobToken, `/media/${mediaId}`);
    expect(download.status).toBe(200);
    expect(download.headers.get("content-type")).toBe("image/jpeg");
    expect((await download.arrayBuffer()).byteLength).toBeGreaterThan(0);
  });

  it("rejects media the sender did not upload to this family, storing nothing", async () => {
    const { family, aliceOther, aliceToken, bobToken, messages } =
      await chatRoom();
    const bobsPhoto = await upload(bobToken, family.id);
    const otherFamilyPhoto = await upload(aliceToken, aliceOther.id);

    for (const mediaId of [bobsPhoto, otherFamilyPhoto, crypto.randomUUID()]) {
      await expectOutsider404(
        await call(aliceToken, messages, photoMessage(mediaId))
      );
    }
    expect(await api.prisma.message.count()).toBe(0);
  });

  it("keeps an outsider from sending into the chat or downloading its photo", async () => {
    const { family, aliceToken, malloryToken, messages } = await chatRoom();
    const mediaId = await upload(aliceToken, family.id);
    expect(
      (await call(aliceToken, messages, photoMessage(mediaId))).status
    ).toBe(201);

    await expectOutsider404(
      await call(malloryToken, messages, photoMessage(mediaId))
    );
    await expectOutsider404(await call(malloryToken, `/media/${mediaId}`));
    expect(await api.prisma.message.count()).toBe(1);
  });
});
