import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import sharp from "sharp";
import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

// F18 photo messages: a PHOTO message references a sanitized media object
// uploaded to the conversation's family. Only the readers of the conversation
// it was sent in may download it; unattached media stays uploader-only.
describe("Photo messages (F18, #42)", () => {
  let api: TestApp;
  let mediaDir: string;

  beforeAll(async () => {
    mediaDir = await mkdtemp(path.join(tmpdir(), "fc-chat-photo-e2e-"));
    api = await startTestApp({
      env: {
        MEDIA_STORAGE_DIR: mediaDir,
        RATE_LIMIT_LOGIN_IP: "100/60",
      },
    });
  });

  afterAll(async () => {
    await api?.close();
    if (mediaDir) await rm(mediaDir, { recursive: true, force: true });
  }, 60_000);

  const auth = (token: string) => ({
    ...clientHeaders,
    Authorization: `Bearer ${token}`,
  });

  const call = (token: string, method: string, path: string, body?: unknown) =>
    fetch(`${api.url}/v1${path}`, {
      method,
      headers: {
        ...auth(token),
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  async function jpeg(): Promise<Buffer> {
    return sharp({
      create: {
        width: 64,
        height: 48,
        channels: 3,
        background: { r: 120, g: 180, b: 220 },
      },
    })
      .jpeg()
      .toBuffer();
  }

  async function upload(familyId: string, token: string) {
    const form = new FormData();
    form.append(
      "file",
      new Blob([new Uint8Array(await jpeg())], { type: "image/jpeg" }),
      "chat.jpg"
    );
    const response = await fetch(`${api.url}/v1/families/${familyId}/media`, {
      method: "POST",
      headers: auth(token),
      body: form,
    });
    expect(response.status).toBe(201);
    return (await response.json()) as { id: string };
  }

  /**
   * Alice and Bob are in one family (their group chat and DM); Carol is in
   * the same family but in no DM with them; Mallory owns another family.
   */
  async function family() {
    const [alice, bob, carol, mallory] = await Promise.all(
      ["Alice", "Bob", "Carol", "Mallory"].map((displayName) =>
        createUser(api.prisma, { displayName })
      )
    );
    const home = await createFamily(api.prisma, {
      owner: alice!,
      members: [bob!, carol!],
    });
    const other = await createFamily(api.prisma, { owner: mallory! });
    const [aliceToken, bobToken, carolToken, malloryToken] = await Promise.all(
      [alice!, bob!, carol!, mallory!].map((user) => loginAs(api.url, user))
    );
    const group = (await (
      await call(aliceToken!, "GET", `/families/${home.id}/conversations/group`)
    ).json()) as { id: string };
    const dm = (await (
      await call(
        aliceToken!,
        "POST",
        `/families/${home.id}/conversations/direct`,
        {
          userId: bob!.id,
        }
      )
    ).json()) as { id: string };
    return {
      home,
      otherFamilyId: other.id,
      group: `/conversations/${group.id}/messages`,
      dm: `/conversations/${dm.id}/messages`,
      leave: `/families/${home.id}/leave`,
      aliceToken: aliceToken!,
      bobToken: bobToken!,
      carolToken: carolToken!,
      malloryToken: malloryToken!,
    };
  }

  /** Reads the whole body, so the stream is closed before the app shuts down. */
  const download = async (token: string, mediaId: string) => {
    const response = await call(token, "GET", `/media/${mediaId}`);
    // A 404 body is left unread for expectOutsider404 to check.
    const bytes =
      response.status === 200
        ? (await response.arrayBuffer()).byteLength
        : undefined;
    return { status: response.status, bytes, response };
  };

  it("sends a photo and shows it in history with its media id", async () => {
    const { home, group, aliceToken, bobToken } = await family();
    const media = await upload(home.id, aliceToken);

    const sent = await call(aliceToken, "POST", group, {
      clientMessageId: crypto.randomUUID(),
      type: "PHOTO",
      mediaId: media.id,
    });

    expect(sent.status).toBe(201);
    expect(await sent.json()).toMatchObject({
      type: "PHOTO",
      body: null,
      mediaId: media.id,
      location: null,
    });
    const history = (await (await call(bobToken, "GET", group)).json()) as {
      items: unknown[];
    };
    expect(history.items).toEqual([
      expect.objectContaining({ type: "PHOTO", mediaId: media.id }),
    ]);
    expect(await download(bobToken, media.id)).toMatchObject({ status: 200 });
  });

  it("returns the stored message on a retry and refuses a different media id", async () => {
    const { home, group, aliceToken } = await family();
    const first = await upload(home.id, aliceToken);
    const second = await upload(home.id, aliceToken);
    const clientMessageId = crypto.randomUUID();
    const send = (mediaId: string) =>
      call(aliceToken, "POST", group, {
        clientMessageId,
        type: "PHOTO",
        mediaId,
      });

    const stored = await send(first.id);
    expect(stored.status).toBe(201);
    const retry = await send(first.id);
    expect(retry.status).toBe(201);
    expect(await retry.json()).toEqual(await stored.json());
    const changed = await send(second.id);
    expect(changed.status).toBe(409);
    expect(await changed.json()).toMatchObject({
      code: "CLIENT_MESSAGE_ID_REUSED",
    });
  });

  it("refuses a photo the sender did not upload, and a random id, with the same 404", async () => {
    const { home, otherFamilyId, group, aliceToken, bobToken, malloryToken } =
      await family();
    const bobMedia = await upload(home.id, bobToken);
    const malloryMedia = await upload(otherFamilyId, malloryToken);

    const send = (mediaId: string) =>
      call(aliceToken, "POST", group, {
        clientMessageId: crypto.randomUUID(),
        type: "PHOTO",
        mediaId,
      });

    await expectOutsider404(await send(bobMedia.id));
    await expectOutsider404(await send(crypto.randomUUID()));
    await expectOutsider404(await send(malloryMedia.id));
  });

  it("lets only conversation readers download a chat photo", async () => {
    const { home, group, dm, aliceToken, bobToken, carolToken } =
      await family();
    const groupMedia = await upload(home.id, aliceToken);
    const dmMedia = await upload(home.id, aliceToken);
    await call(aliceToken, "POST", group, {
      clientMessageId: crypto.randomUUID(),
      type: "PHOTO",
      mediaId: groupMedia.id,
    });
    // Carol is an active family member but not in Alice and Bob's DM.
    await call(aliceToken, "POST", dm, {
      clientMessageId: crypto.randomUUID(),
      type: "PHOTO",
      mediaId: dmMedia.id,
    });

    for (const mediaId of [groupMedia.id, dmMedia.id]) {
      expect(await download(bobToken, mediaId)).toMatchObject({ status: 200 });
      expect(await download(aliceToken, mediaId)).toMatchObject({
        status: 200,
      });
    }
    // The group reader may read the group photo, never the DM one.
    expect(await download(carolToken, groupMedia.id)).toMatchObject({
      status: 200,
    });
    await expectOutsider404((await download(carolToken, dmMedia.id)).response);
  });

  it("serves unattached media to its uploader only", async () => {
    const { home, aliceToken, bobToken } = await family();
    const media = await upload(home.id, aliceToken);

    expect(await download(aliceToken, media.id)).toMatchObject({ status: 200 });
    await expectOutsider404((await download(bobToken, media.id)).response);
  });

  it("hides a chat photo from a member who left the family", async () => {
    const { home, group, leave, aliceToken, bobToken } = await family();
    const media = await upload(home.id, aliceToken);
    await call(aliceToken, "POST", group, {
      clientMessageId: crypto.randomUUID(),
      type: "PHOTO",
      mediaId: media.id,
    });

    expect(await download(bobToken, media.id)).toMatchObject({ status: 200 });
    expect(
      (await call(bobToken, "POST", leave, { requestId: crypto.randomUUID() }))
        .ok
    ).toBe(true);
    await expectOutsider404((await download(bobToken, media.id)).response);
    // The photo stays in the family's history for those still in it.
    expect((await call(aliceToken, "GET", group)).status).toBe(200);
  });
});
