import { mkdtemp, readdir, rm, utimes, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import type { ConversationAccessPolicy } from "../src/modules/chat/application/chat.use-cases.js";
import { ChatAttachmentAccess } from "../src/modules/chat/application/chat-attachment-access.js";
import { PrismaChatRepository } from "../src/modules/chat/infrastructure/prisma-chat.repository.js";
import { AttachmentAccessRegistry } from "../src/modules/media/application/attachment-access.js";
import {
  CleanOrphanMediaUseCase,
  ORPHAN_MEDIA_AGE_MS,
} from "../src/modules/media/application/clean-orphan-media.use-case.js";
import { LocalDiskFileStorage } from "../src/modules/media/infrastructure/local-disk-file-storage.js";
import { PrismaOrphanMediaStore } from "../src/modules/media/infrastructure/prisma-media.repository.js";

const HOUR = 3_600_000;

// Real PostgreSQL, a temporary media directory and a fake clock. Chat is the
// attaching module, wired the way ChatModule registers it.
describe("Orphan media cleanup (W3-N4) with PostgreSQL", () => {
  const prisma = new PrismaService();
  const previousDir = process.env.MEDIA_STORAGE_DIR;
  let now = new Date();
  let dir: string;
  let storage: LocalDiskFileStorage;
  let job: CleanOrphanMediaUseCase;
  let profileId: string;
  let familyId: string;
  let conversationId: string;

  beforeAll(async () => {
    await prisma.$connect();
    dir = await mkdtemp(join(tmpdir(), "fc-orphan-"));
    process.env.MEDIA_STORAGE_DIR = dir;
    storage = new LocalDiskFileStorage();
    const registry = new AttachmentAccessRegistry();
    registry.register(
      new ChatAttachmentAccess(
        new PrismaChatRepository(prisma),
        {} as ConversationAccessPolicy
      )
    );
    job = new CleanOrphanMediaUseCase(
      new PrismaOrphanMediaStore(prisma),
      storage,
      registry,
      { now: () => now }
    );
    profileId = (
      await prisma.profile.create({
        data: {
          email: `orphan-${crypto.randomUUID()}@example.test`,
          password_hash: "test-only-hash",
          display_name: "Orphan",
        },
      })
    ).id;
    familyId = (await prisma.family.create({ data: { name: "Orphan" } })).id;
    conversationId = (
      await prisma.conversation.create({
        data: { family_id: familyId, type: "GROUP", group_family_id: familyId },
      })
    ).id;
  });

  afterAll(async () => {
    await prisma.family.deleteMany({ where: { id: familyId } });
    await prisma.profile.deleteMany({ where: { id: profileId } });
    await prisma.$disconnect();
    await rm(dir, { recursive: true, force: true });
    if (previousDir === undefined) delete process.env.MEDIA_STORAGE_DIR;
    else process.env.MEDIA_STORAGE_DIR = previousDir;
  });

  async function upload(createdAt: Date) {
    const storageKey = await storage.save(Uint8Array.from([0xff, 0xd8]));
    return prisma.media.create({
      data: {
        family_id: familyId,
        uploader_id: profileId,
        storage_key: storageKey,
        mime_type: "image/jpeg",
        size_bytes: 2,
        width: 1,
        height: 1,
        created_at: createdAt,
      },
    });
  }

  async function sendPhoto(mediaId: string, deleted = false) {
    await prisma.message.create({
      data: {
        conversation_id: conversationId,
        sender_id: profileId,
        client_message_id: crypto.randomUUID(),
        type: "PHOTO",
        attachment_path: mediaId,
        deleted_at: deleted ? now : null,
      },
    });
  }

  const rowExists = async (id: string) =>
    (await prisma.media.count({ where: { id } })) === 1;
  const files = () => readdir(dir);

  it("deletes a photo nobody attached once the grace period has passed", async () => {
    now = new Date();
    const orphan = await upload(new Date(now.getTime() - 23 * HOUR));
    const sent = await upload(new Date(now.getTime() - 23 * HOUR));
    await sendPhoto(sent.id);
    const sentThenDeleted = await upload(new Date(now.getTime() - 23 * HOUR));
    await sendPhoto(sentThenDeleted.id, true);

    await job.execute();
    expect(await rowExists(orphan.id)).toBe(true);

    now = new Date(now.getTime() + 2 * HOUR);
    const report = await job.execute();

    expect(report.unattached).toBeGreaterThanOrEqual(1);
    expect(await rowExists(orphan.id)).toBe(false);
    expect(await files()).not.toContain(orphan.storage_key);
    for (const kept of [sent, sentThenDeleted]) {
      expect(await rowExists(kept.id)).toBe(true);
      expect(await files()).toContain(kept.storage_key);
    }
  });

  it("deletes an old file whose row is gone, but not a fresh one or a non-key file", async () => {
    now = new Date();
    const oldTime = new Date(now.getTime() - ORPHAN_MEDIA_AGE_MS - HOUR);
    const stray = await storage.save(Uint8Array.from([1]));
    await utimes(join(dir, stray), oldTime, oldTime);
    const fresh = await storage.save(Uint8Array.from([2]));
    await writeFile(join(dir, "README"), "not ours");
    await utimes(join(dir, "README"), oldTime, oldTime);

    const dry = await job.execute({ dryRun: true });
    expect(dry.strayFiles).toBe(1);
    expect(await files()).toContain(stray);

    await job.execute();

    const left = await files();
    expect(left).not.toContain(stray);
    expect(left).toContain(fresh);
    expect(left).toContain("README");
    expect((await job.execute()).strayFiles).toBe(0);
  });
});
