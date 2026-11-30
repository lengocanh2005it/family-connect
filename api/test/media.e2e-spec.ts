import { mkdtemp, readdir, readFile, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { JwtService } from "@nestjs/jwt";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import sharp from "sharp";
import { AppModule } from "../src/app.module.js";
import { configureApp } from "../src/configure-app.js";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { useRealtimeAdapter } from "../src/modules/realtime/realtime.setup.js";

// W2-T2 / W2-T3 / W2-T6 (media part): private photo storage, EXIF stripped.
const SECRET = "w2-t2-media-test-secret-32-bytes!!";
const MAX = 10 * 1024 * 1024;
const notFound = { code: "NOT_FOUND", message: "Not found" };
const clientHeaders = {
  "X-Client-Platform": "android",
  "X-Client-Version": "2.0.0",
};

// Synthetic coordinates only (AGENTS.md: no real data in tests).
const GPS_EXIF = {
  IFD0: { Make: "TestCam" },
  IFD3: {
    GPSLatitudeRef: "N",
    GPSLatitude: "10/1 46/1 0/1",
    GPSLongitudeRef: "E",
    GPSLongitude: "106/1 41/1 0/1",
  },
};

function photo() {
  return sharp({
    create: { width: 12, height: 8, channels: 3, background: "#88aa44" },
  });
}

describe("Media API with PostgreSQL", () => {
  let app: NestFastifyApplication;
  let prisma: PrismaService;
  let url: string;
  let storageDir: string;
  let ids: {
    familyId: string;
    otherFamilyId: string;
    aliceId: string;
    bobId: string;
    outsiderId: string;
  };
  const signer = new JwtService({ secret: SECRET });
  const previous = {
    secret: process.env.JWT_SECRET,
    dir: process.env.MEDIA_STORAGE_DIR,
  };

  beforeAll(async () => {
    storageDir = await mkdtemp(join(tmpdir(), "fc-media-e2e-"));
    process.env.JWT_SECRET = SECRET;
    process.env.MEDIA_STORAGE_DIR = storageDir;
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
  });

  afterAll(async () => {
    if (app) await app.close();
    await rm(storageDir, { recursive: true, force: true });
    if (previous.secret === undefined) delete process.env.JWT_SECRET;
    else process.env.JWT_SECRET = previous.secret;
    if (previous.dir === undefined) delete process.env.MEDIA_STORAGE_DIR;
    else process.env.MEDIA_STORAGE_DIR = previous.dir;
  });

  beforeEach(async () => {
    ids = {
      familyId: crypto.randomUUID(),
      otherFamilyId: crypto.randomUUID(),
      aliceId: crypto.randomUUID(),
      bobId: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
    };
    await prisma.profile.createMany({
      data: [ids.aliceId, ids.bobId, ids.outsiderId].map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "E2E profile",
      })),
    });
    await prisma.family.createMany({
      data: [
        { id: ids.familyId, name: "Media family" },
        { id: ids.otherFamilyId, name: "Other family" },
      ],
    });
    await prisma.familyMember.createMany({
      data: [
        { family_id: ids.familyId, user_id: ids.aliceId, role: "OWNER" },
        { family_id: ids.familyId, user_id: ids.bobId, role: "MEMBER" },
        {
          family_id: ids.otherFamilyId,
          user_id: ids.outsiderId,
          role: "OWNER",
        },
      ],
    });
  });

  afterEach(async () => {
    await prisma.family.deleteMany({
      where: { id: { in: [ids.familyId, ids.otherFamilyId] } },
    });
    await prisma.profile.deleteMany({
      where: { id: { in: [ids.aliceId, ids.bobId, ids.outsiderId] } },
    });
  });

  async function tokenFor(profileId: string) {
    const session = await prisma.authSession.create({
      data: {
        profile_id: profileId,
        expires_at: new Date(Date.now() + 60_000),
      },
    });
    return signer.signAsync(
      { sub: profileId, sid: session.id },
      { expiresIn: 60 }
    );
  }

  async function upload(
    familyId: string,
    as: string,
    bytes: Uint8Array,
    declaredType = "image/jpeg"
  ) {
    const form = new FormData();
    form.append(
      "file",
      new Blob([Buffer.from(bytes)], { type: declaredType }),
      "photo.jpg"
    );
    return fetch(`${url}/v1/families/${familyId}/media`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await tokenFor(as)}`,
      },
      body: form,
    });
  }

  async function download(mediaId: string, as?: string) {
    const headers = new Headers(clientHeaders);
    if (as) headers.set("Authorization", `Bearer ${await tokenFor(as)}`);
    return fetch(`${url}/v1/media/${mediaId}`, { headers });
  }

  async function storedFiles() {
    return readdir(storageDir).catch(() => [] as string[]);
  }

  it("strips GPS EXIF: the stored and downloaded copies carry no metadata", async () => {
    const original = await photo().jpeg().withExif(GPS_EXIF).toBuffer();
    expect((await sharp(original).metadata()).exif).toBeDefined();

    const created = await upload(ids.familyId, ids.aliceId, original);
    expect(created.status).toBe(201);
    const body = await created.json();
    expect(body).toEqual({
      id: expect.any(String),
      familyId: ids.familyId,
      uploaderId: ids.aliceId,
      mimeType: "image/jpeg",
      sizeBytes: expect.any(Number),
      width: 12,
      height: 8,
      createdAt: expect.any(String),
    });

    // Not attached to anything yet: only the uploader can read it (#42).
    const res = await download(body.id, ids.aliceId);
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toBe("image/jpeg");
    expect(res.headers.get("cache-control")).toBe("private, no-store");
    const served = Buffer.from(await res.arrayBuffer());
    expect(served.byteLength).toBe(body.sizeBytes);
    const servedMeta = await sharp(served).metadata();
    expect(servedMeta.exif).toBeUndefined();
    expect(served.includes(Buffer.from("TestCam"))).toBe(false);

    // The file on the volume has a random name and no metadata either.
    const row = await prisma.media.findUniqueOrThrow({
      where: { id: body.id },
    });
    expect(row.storage_key).toMatch(/^[0-9a-f]{32}$/);
    expect(JSON.stringify(body)).not.toContain(row.storage_key);
    const onDisk = await readFile(join(storageDir, row.storage_key));
    expect((await sharp(onDisk).metadata()).exif).toBeUndefined();
  });

  it("detects the type from the bytes, not the declared Content-Type", async () => {
    const png = await photo().png().toBuffer();

    const res = await upload(ids.familyId, ids.aliceId, png, "image/jpeg");

    expect(res.status).toBe(201);
    expect((await res.json()).mimeType).toBe("image/png");
  });

  it("rejects a wrong type even when it claims to be a JPEG", async () => {
    const before = await storedFiles();
    const gif = Buffer.from("GIF89a\x01\x00\x01\x00\x00\x00\x00;");

    const res = await upload(ids.familyId, ids.aliceId, gif, "image/jpeg");

    expect(res.status).toBe(415);
    expect((await res.json()).code).toBe("UNSUPPORTED_MEDIA_TYPE");
    expect(await storedFiles()).toEqual(before);
    expect(
      await prisma.media.count({ where: { family_id: ids.familyId } })
    ).toBe(0);
  });

  it("rejects a file over 10 MB", async () => {
    const before = await storedFiles();
    const big = Buffer.alloc(MAX + 1);
    big.set([0xff, 0xd8, 0xff, 0xe0]);

    const res = await upload(ids.familyId, ids.aliceId, big);

    expect(res.status).toBe(413);
    expect((await res.json()).code).toBe("PAYLOAD_TOO_LARGE");
    expect(await storedFiles()).toEqual(before);
  });

  it("rejects a body that is not multipart", async () => {
    const res = await fetch(`${url}/v1/families/${ids.familyId}/media`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await tokenFor(ids.aliceId)}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ file: "not a photo" }),
    });

    expect(res.status).toBe(415);
    expect((await res.json()).code).toBe("UNSUPPORTED_MEDIA_TYPE");
  });

  describe("outsiders", () => {
    it("cannot upload into a family they are not in", async () => {
      const jpeg = await photo().jpeg().toBuffer();

      const res = await upload(ids.familyId, ids.outsiderId, jpeg);

      expect(res.status).toBe(404);
      expect(await res.json()).toEqual(notFound);
      expect(
        await prisma.media.count({ where: { family_id: ids.familyId } })
      ).toBe(0);
    });

    it("get 404 on upload whatever body they send", async () => {
      const res = await fetch(`${url}/v1/families/${ids.familyId}/media`, {
        method: "POST",
        headers: {
          ...clientHeaders,
          Authorization: `Bearer ${await tokenFor(ids.outsiderId)}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ file: "not a photo" }),
      });

      expect(res.status).toBe(404);
      expect(await res.json()).toEqual(notFound);
    });

    it("get 404 on a family photo, the same as for an unknown id", async () => {
      const created = await upload(
        ids.familyId,
        ids.aliceId,
        await photo().jpeg().toBuffer()
      );
      const { id } = await created.json();

      const outsider = await download(id, ids.outsiderId);
      const unknown = await download(crypto.randomUUID(), ids.aliceId);

      expect(outsider.status).toBe(404);
      expect(await outsider.json()).toEqual(notFound);
      expect(unknown.status).toBe(404);
      expect(await unknown.json()).toEqual(notFound);
    });

    it("include the uploader once they left the family", async () => {
      const created = await upload(
        ids.familyId,
        ids.aliceId,
        await photo().jpeg().toBuffer()
      );
      const { id } = await created.json();
      await prisma.familyMember.update({
        where: {
          family_id_user_id: { family_id: ids.familyId, user_id: ids.aliceId },
        },
        data: { status: "INACTIVE" },
      });

      const res = await download(id, ids.aliceId);

      expect(res.status).toBe(404);
    });

    it("include another member while the photo is attached to nothing", async () => {
      const created = await upload(
        ids.familyId,
        ids.aliceId,
        await photo().jpeg().toBuffer()
      );
      const { id } = await created.json();

      expect((await download(id, ids.aliceId)).status).toBe(200);
      const res = await download(id, ids.bobId);
      expect(res.status).toBe(404);
      expect(await res.json()).toEqual(notFound);
    });
  });

  it("requires a token and a UUID", async () => {
    expect((await download(crypto.randomUUID())).status).toBe(401);
    expect((await download("not-a-uuid", ids.aliceId)).status).toBe(400);
  });
});
