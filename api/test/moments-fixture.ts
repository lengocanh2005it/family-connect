import { mkdtemp, rm } from "node:fs/promises";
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

/**
 * Shared e2e setup for the Moments suites: the real app on PostgreSQL, a temp
 * media directory, and three people: Alice and Bob in one family, an
 * outsider who owns another family.
 */
const SECRET = "moments-e2e-test-secret-32-bytes!!";
export const notFound = { code: "NOT_FOUND", message: "Not found" };
const clientHeaders = {
  "X-Client-Platform": "android",
  "X-Client-Version": "2.0.0",
};

export type People = {
  familyId: string;
  otherFamilyId: string;
  aliceId: string;
  bobId: string;
  outsiderId: string;
};

export class MomentsFixture {
  app!: NestFastifyApplication;
  prisma!: PrismaService;
  url!: string;
  ids!: People;
  private storageDir!: string;
  private readonly signer = new JwtService({ secret: SECRET });
  private readonly previous = {
    secret: process.env.JWT_SECRET,
    dir: process.env.MEDIA_STORAGE_DIR,
  };

  async start() {
    this.storageDir = await mkdtemp(join(tmpdir(), "fc-moments-e2e-"));
    process.env.JWT_SECRET = SECRET;
    process.env.MEDIA_STORAGE_DIR = this.storageDir;
    const module = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    this.app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(this.app);
    useRealtimeAdapter(this.app);
    await this.app.listen(0, "127.0.0.1");
    this.url = await this.app.getUrl();
    this.prisma = this.app.get(PrismaService);
  }

  async stop() {
    if (this.app) await this.app.close();
    await rm(this.storageDir, { recursive: true, force: true });
    restore("JWT_SECRET", this.previous.secret);
    restore("MEDIA_STORAGE_DIR", this.previous.dir);
  }

  async seed() {
    const ids = (this.ids = {
      familyId: crypto.randomUUID(),
      otherFamilyId: crypto.randomUUID(),
      aliceId: crypto.randomUUID(),
      bobId: crypto.randomUUID(),
      outsiderId: crypto.randomUUID(),
    });
    await this.prisma.profile.createMany({
      data: [ids.aliceId, ids.bobId, ids.outsiderId].map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "E2E profile",
      })),
    });
    await this.prisma.family.createMany({
      data: [
        { id: ids.familyId, name: "Moments family" },
        { id: ids.otherFamilyId, name: "Other family" },
      ],
    });
    await this.prisma.familyMember.createMany({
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
  }

  async clean() {
    const { familyId, otherFamilyId, aliceId, bobId, outsiderId } = this.ids;
    await this.prisma.family.deleteMany({
      where: { id: { in: [familyId, otherFamilyId] } },
    });
    await this.prisma.profile.deleteMany({
      where: { id: { in: [aliceId, bobId, outsiderId] } },
    });
  }

  /** Marks a member as having left the family. */
  async leave(familyId: string, userId: string) {
    await this.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: userId } },
      data: { status: "INACTIVE" },
    });
  }

  async token(profileId: string) {
    const session = await this.prisma.authSession.create({
      data: {
        profile_id: profileId,
        expires_at: new Date(Date.now() + 60_000),
      },
    });
    return this.signer.signAsync(
      { sub: profileId, sid: session.id },
      { expiresIn: 60 }
    );
  }

  /** Calls the API as `as` (no token when undefined) with an optional JSON body. */
  async call(method: string, path: string, as?: string, body?: unknown) {
    const headers = new Headers(clientHeaders);
    if (as) headers.set("Authorization", `Bearer ${await this.token(as)}`);
    if (body !== undefined) headers.set("Content-Type", "application/json");
    return fetch(`${this.url}/v1${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  }

  /** Uploads a photo (a small JPEG by default) and returns its media id. */
  async upload(as: string, familyId: string, bytes?: Buffer): Promise<string> {
    const form = new FormData();
    const file = bytes ?? (await tinyJpeg());
    form.append(
      "file",
      new Blob([Buffer.from(file)], { type: "image/jpeg" }),
      "p.jpg"
    );
    const res = await fetch(`${this.url}/v1/families/${familyId}/media`, {
      method: "POST",
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${await this.token(as)}`,
      },
      body: form,
    });
    if (res.status !== 201) throw new Error(`upload failed: ${res.status}`);
    return ((await res.json()) as { id: string }).id;
  }

  /** Uploads a photo and posts it as a moment; returns the moment body. */
  async post(
    as: string,
    familyId: string,
    extra: Record<string, unknown> = {}
  ) {
    const mediaId = await this.upload(as, familyId);
    const res = await this.call("POST", `/families/${familyId}/moments`, as, {
      requestId: crypto.randomUUID(),
      mediaIds: [mediaId],
      ...extra,
    });
    if (res.status !== 201) throw new Error(`post failed: ${res.status}`);
    return (await res.json()) as { id: string; mediaIds: string[] };
  }
}

export function tinyJpeg(): Promise<Buffer> {
  return sharp({
    create: { width: 4, height: 3, channels: 3, background: "#4477aa" },
  })
    .jpeg()
    .toBuffer();
}

function restore(name: string, value: string | undefined) {
  if (value === undefined) delete process.env[name];
  else process.env[name] = value;
}
