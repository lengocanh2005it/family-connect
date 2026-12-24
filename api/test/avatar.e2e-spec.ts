/**
 * Profile pictures (#414): who may load one, and that the stored file is clean.
 * The outsider and leaver rules are also in route-security.e2e-spec.ts.
 */
import { mkdtemp, readdir, rm } from "node:fs/promises";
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

describe("Profile picture", () => {
  let api: TestApp;
  let mediaDir: string;

  beforeAll(async () => {
    mediaDir = await mkdtemp(path.join(tmpdir(), "fc-avatar-e2e-"));
    api = await startTestApp({
      env: { MEDIA_STORAGE_DIR: mediaDir, RATE_LIMIT_LOGIN_IP: "100/60" },
    });
  });

  afterAll(async () => {
    await api?.close();
    if (mediaDir) await rm(mediaDir, { recursive: true, force: true });
  }, 15_000);

  const call = (method: string, token: string, url: string, body?: FormData) =>
    fetch(`${api.url}${url}`, {
      method,
      headers: { ...clientHeaders, Authorization: `Bearer ${token}` },
      body,
    });

  async function upload(token: string, bytes?: Buffer) {
    const photo =
      bytes ??
      (await sharp({
        create: { width: 90, height: 40, channels: 3, background: "#4080c0" },
      })
        .jpeg()
        .withExif({
          IFD3: { GPSLatitudeRef: "N", GPSLatitude: "10/1 46/1 0/1" },
        })
        .toBuffer());
    const form = new FormData();
    form.append("file", new Blob([new Uint8Array(photo)]), "me.jpg");
    return call("PUT", token, "/v1/me/avatar", form);
  }

  async function arrange() {
    const an = await createUser(api.prisma, { displayName: "An" });
    const binh = await createUser(api.prisma, { displayName: "Binh" });
    const outsider = await createUser(api.prisma, { displayName: "Chi" });
    const family = await createFamily(api.prisma, {
      owner: an,
      members: [binh],
    });
    await createFamily(api.prisma, { owner: outsider });
    return {
      an,
      binh,
      family,
      anToken: await loginAs(api.url, an),
      binhToken: await loginAs(api.url, binh),
      outsiderToken: await loginAs(api.url, outsider),
    };
  }

  it("stores a clean square picture and tells the family its version", async () => {
    const { an, family, anToken, binhToken } = await arrange();
    const cursor = (await (
      await call("GET", binhToken, `/v1/families/${family.id}/members/changes`)
    ).json()) as { nextCursor: string };

    const set = await upload(anToken);
    expect(set.status).toBe(200);
    const { avatarVersion } = (await set.json()) as { avatarVersion: string };
    expect(avatarVersion).toMatch(/^[0-9a-f]{16}$/);

    const me = await (await call("GET", anToken, "/v1/me")).json();
    expect(me).toMatchObject({ avatarVersion });
    const members = await (
      await call("GET", binhToken, `/v1/families/${family.id}/members`)
    ).json();
    expect(members).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ displayName: "An", avatarVersion }),
        expect.objectContaining({ displayName: "Binh", avatarVersion: null }),
      ])
    );
    const changes = (await (
      await call(
        "GET",
        binhToken,
        `/v1/families/${family.id}/members/changes?since=${encodeURIComponent(cursor.nextCursor)}`
      )
    ).json()) as { changes: unknown[] };
    expect(changes.changes).toEqual([
      expect.objectContaining({ userId: an.id, avatarVersion }),
    ]);

    const picture = await call(
      "GET",
      binhToken,
      `/v1/profiles/${an.id}/avatar`
    );
    expect(picture.status).toBe(200);
    expect(picture.headers.get("content-type")).toBe("image/jpeg");
    expect(picture.headers.get("cache-control")).toBe("private, no-store");
    const metadata = await sharp(
      Buffer.from(await picture.arrayBuffer())
    ).metadata();
    expect(metadata).toMatchObject({ format: "jpeg", width: 512, height: 512 });
    expect(metadata.exif).toBeUndefined();
  });

  it("hides the picture from an outsider and, both ways, after someone leaves", async () => {
    const { an, binh, family, anToken, binhToken, outsiderToken } =
      await arrange();
    await upload(anToken);
    await upload(binhToken);
    const anPicture = `/v1/profiles/${an.id}/avatar`;
    const binhPicture = `/v1/profiles/${binh.id}/avatar`;
    expect((await call("GET", binhToken, anPicture)).status).toBe(200);
    expect((await call("GET", anToken, binhPicture)).status).toBe(200);
    await expectOutsider404(await call("GET", outsiderToken, anPicture));

    await api.prisma.familyMember.update({
      where: {
        family_id_user_id: { family_id: family.id, user_id: binh.id },
      },
      data: { status: "INACTIVE" },
    });

    await expectOutsider404(await call("GET", binhToken, anPicture));
    await expectOutsider404(await call("GET", anToken, binhPicture));
    expect((await call("GET", binhToken, binhPicture)).status).toBe(200);
  });

  it("queues the old file for deletion when the picture is replaced or removed", async () => {
    const { an, anToken } = await arrange();
    const storedPath = async () =>
      (
        await api.prisma.profile.findUniqueOrThrow({
          where: { id: an.id },
          select: { avatar_path: true },
        })
      ).avatar_path;
    const queued = async () =>
      (
        await api.prisma.familyCleanupTask.findMany({
          where: { kind: "MEDIA_DELETE" },
          select: { storage_path: true },
        })
      ).map((task) => task.storage_path);

    await upload(anToken);
    const first = await storedPath();
    await upload(anToken);
    const second = await storedPath();
    expect(second).not.toBe(first);
    expect(await queued()).toEqual([first]);

    expect((await call("DELETE", anToken, "/v1/me/avatar")).status).toBe(204);
    expect(await storedPath()).toBeNull();
    expect((await queued()).sort()).toEqual([first, second].sort());
    await expectOutsider404(
      await call("GET", anToken, `/v1/profiles/${an.id}/avatar`)
    );
    // Removing again is not an error.
    expect((await call("DELETE", anToken, "/v1/me/avatar")).status).toBe(204);
  });

  it("refuses a file that is not an image and keeps nothing", async () => {
    const { anToken } = await arrange();
    const before = (await readdir(mediaDir)).length;
    const response = await upload(anToken, Buffer.from("not an image"));
    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({ code: "VALIDATION_FAILED" });
    expect((await readdir(mediaDir)).length).toBe(before);
  });
});
