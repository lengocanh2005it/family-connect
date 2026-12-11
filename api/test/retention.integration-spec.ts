import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaFamilyRepository } from "../src/modules/family/infrastructure/prisma-family.repository.js";
import { PrismaMediaRepository } from "../src/modules/moments/infrastructure/prisma-media.repository.js";
import { PrismaLocationShareRepository } from "../src/modules/location/infrastructure/prisma-location-share.repository.js";
import { resetDatabase } from "./support/database.js";

const NOW = new Date("2026-12-10T12:00:00.000Z");
const HOUR = 60 * 60_000;

function hoursAgo(hours: number): Date {
  return new Date(NOW.getTime() - hours * HOUR);
}

describe("Retention predicates (real PostgreSQL)", () => {
  const prisma = new PrismaService();
  const locationShares = new PrismaLocationShareRepository(prisma, {
    now: () => NOW,
  } as never);
  const media = new PrismaMediaRepository(
    prisma,
    new PrismaFamilyRepository(prisma)
  );

  beforeAll(async () => {
    await prisma.$connect();
  });

  afterAll(async () => {
    await prisma.$disconnect();
  });

  beforeEach(async () => {
    await resetDatabase(prisma);
  });

  async function seedBase() {
    const suffix = crypto.randomUUID().slice(0, 8);
    const owner = await prisma.profile.create({
      data: {
        email: `owner-${suffix}@example.test`,
        password_hash: "hash",
        display_name: "Owner",
      },
    });
    const family = await prisma.family.create({
      data: { name: `Family ${suffix}` },
    });
    await prisma.familyMember.create({
      data: { family_id: family.id, user_id: owner.id, role: "OWNER" },
    });
    return { owner, family };
  }

  it("materializes expiry at the boundary and deletes only samples older than 24h across states", async () => {
    const { owner, family } = await seedBase();
    const activeDue = await prisma.locationShare.create({
      data: {
        family_id: family.id,
        owner_user_id: owner.id,
        command_id: crypto.randomUUID(),
        state: "ACTIVE",
        started_at: hoursAgo(48),
        expires_at: NOW,
      },
    });
    const activeFuture = await prisma.locationShare.create({
      data: {
        family_id: family.id,
        owner_user_id: owner.id,
        command_id: crypto.randomUUID(),
        state: "ACTIVE",
        started_at: hoursAgo(1),
        expires_at: new Date(NOW.getTime() + HOUR),
      },
    });
    const stopped = await prisma.locationShare.create({
      data: {
        family_id: family.id,
        owner_user_id: owner.id,
        command_id: crypto.randomUUID(),
        state: "STOPPED",
        started_at: hoursAgo(72),
        expires_at: new Date(NOW.getTime() + HOUR),
        revoked_at: hoursAgo(2),
      },
    });

    await prisma.locationSample.createMany({
      data: [
        {
          share_id: activeDue.id,
          client_sample_id: "old-due",
          seq: 1,
          lat: 10.7769,
          lon: 106.7009,
          accuracy_m: 10,
          captured_at: hoursAgo(1),
          received_at: hoursAgo(24),
        },
        {
          share_id: activeFuture.id,
          client_sample_id: "older-future",
          seq: 1,
          lat: 10.7769,
          lon: 106.7009,
          accuracy_m: 10,
          captured_at: hoursAgo(1),
          received_at: new Date(NOW.getTime() - 24 * HOUR - 1),
        },
        {
          share_id: stopped.id,
          client_sample_id: "fresh-stopped",
          seq: 1,
          lat: 10.7769,
          lon: 106.7009,
          accuracy_m: 10,
          captured_at: hoursAgo(72),
          received_at: hoursAgo(2),
        },
      ],
    });

    await locationShares.expireDueShares(NOW, 500);
    await locationShares.deleteSamplesReceivedBefore(
      new Date(NOW.getTime() - 24 * HOUR),
      500
    );

    expect(
      (await prisma.locationShare.findUnique({ where: { id: activeDue.id } }))
        ?.state
    ).toBe("EXPIRED");
    expect(
      (
        await prisma.locationShare.findUnique({
          where: { id: activeFuture.id },
        })
      )?.state
    ).toBe("ACTIVE");
    expect(
      (
        await prisma.locationSample.findMany({
          select: { client_sample_id: true },
        })
      )
        .map((row) => row.client_sample_id)
        .sort()
    ).toEqual(["fresh-stopped", "old-due"]);
    expect(await prisma.locationShare.count()).toBe(3);
  });

  it("limits each retention operation to the requested batch and remains idempotent", async () => {
    const { owner, family } = await seedBase();
    const shareIds: string[] = [];

    for (let index = 0; index < 3; index += 1) {
      const share = await prisma.locationShare.create({
        data: {
          family_id: family.id,
          owner_user_id: owner.id,
          command_id: crypto.randomUUID(),
          state: "ACTIVE",
          started_at: hoursAgo(48),
          expires_at: hoursAgo(1),
        },
      });
      shareIds.push(share.id);
      await prisma.locationSample.create({
        data: {
          share_id: share.id,
          client_sample_id: `old-${index}`,
          seq: 1,
          lat: 10.7769,
          lon: 106.7009,
          accuracy_m: 10,
          captured_at: hoursAgo(1),
          received_at: hoursAgo(25),
        },
      });
    }

    expect(await locationShares.expireDueShares(NOW, 2)).toBe(2);
    expect(
      await locationShares.deleteSamplesReceivedBefore(
        new Date(NOW.getTime() - 24 * HOUR),
        2
      )
    ).toBe(2);
    expect(
      await prisma.locationShare.count({ where: { state: "EXPIRED" } })
    ).toBe(2);
    expect(await prisma.locationSample.count()).toBe(1);

    expect(await locationShares.expireDueShares(NOW, 500)).toBe(1);
    expect(
      await prisma.locationShare.count({ where: { state: "EXPIRED" } })
    ).toBe(3);
    expect(shareIds).toHaveLength(3);
  });

  it("deletes only true orphans and enqueues MEDIA_DELETE in the same transaction", async () => {
    const { owner, family } = await seedBase();
    const conversation = await prisma.conversation.create({
      data: { family_id: family.id, type: "GROUP", group_family_id: family.id },
    });

    const orphan = await prisma.mediaObject.create({
      data: {
        family_id: family.id,
        uploader_id: owner.id,
        storage_path: "orphan.jpg",
        mime_type: "image/jpeg",
        size_bytes: 1024,
        created_at: hoursAgo(48),
      },
    });
    const attached = await prisma.mediaObject.create({
      data: {
        family_id: family.id,
        uploader_id: owner.id,
        storage_path: "attached.jpg",
        mime_type: "image/jpeg",
        size_bytes: 1024,
        created_at: hoursAgo(48),
      },
    });
    const chatOnly = await prisma.mediaObject.create({
      data: {
        family_id: family.id,
        uploader_id: owner.id,
        storage_path: "chat.jpg",
        mime_type: "image/jpeg",
        size_bytes: 1024,
        created_at: hoursAgo(48),
      },
    });
    const boundary = await prisma.mediaObject.create({
      data: {
        family_id: family.id,
        uploader_id: owner.id,
        storage_path: "boundary.jpg",
        mime_type: "image/jpeg",
        size_bytes: 1024,
        created_at: hoursAgo(24),
      },
    });

    const softDeletedMoment = await prisma.moment.create({
      data: {
        family_id: family.id,
        author_id: owner.id,
        request_id: crypto.randomUUID(),
        caption: "soft deleted",
        deleted_at: hoursAgo(1),
      },
    });
    await prisma.momentMedia.create({
      data: { moment_id: softDeletedMoment.id, media_id: attached.id },
    });
    await prisma.message.create({
      data: {
        conversation_id: conversation.id,
        sender_id: owner.id,
        client_message_id: crypto.randomUUID(),
        type: "PHOTO",
        attachment_path: "chat.jpg",
      },
    });

    const cutoff = new Date(NOW.getTime() - 24 * HOUR);
    const candidates = await media.findOrphansCreatedBefore(cutoff, 500);
    expect(candidates.map((row) => row.id)).toEqual([orphan.id]);

    const deleted = await media.deleteOrphansCreatedBefore([orphan.id], cutoff);

    expect(deleted).toBe(1);
    expect(
      (await prisma.mediaObject.findMany({ select: { id: true } }))
        .map((row) => row.id)
        .sort()
    ).toEqual([attached.id, boundary.id, chatOnly.id].sort());
    expect(
      await prisma.familyCleanupTask.findUnique({
        where: { dedup_key: `media:orphan:${orphan.id}` },
      })
    ).toMatchObject({
      kind: "MEDIA_DELETE",
      family_id: family.id,
      storage_path: "orphan.jpg",
    });

    const deletedAgain = await media.deleteOrphansCreatedBefore(
      [orphan.id],
      cutoff
    );
    expect(deletedAgain).toBe(0);
    expect(
      await prisma.familyCleanupTask.count({
        where: { dedup_key: `media:orphan:${orphan.id}` },
      })
    ).toBe(1);
  });

  it("serializes a concurrent attach behind the orphan-delete lock instead of cascading it away", async () => {
    const { owner, family } = await seedBase();
    const orphan = await prisma.mediaObject.create({
      data: {
        family_id: family.id,
        uploader_id: owner.id,
        storage_path: "race.jpg",
        mime_type: "image/jpeg",
        size_bytes: 1024,
        created_at: hoursAgo(48),
      },
    });
    const moment = await prisma.moment.create({
      data: {
        family_id: family.id,
        author_id: owner.id,
        request_id: crypto.randomUUID(),
        caption: "concurrent attach",
      },
    });

    let releaseCleanup!: () => void;
    let cleanupLocked!: () => void;
    const cleanupDone = new Promise<void>((resolve) => {
      cleanupLocked = resolve;
    });
    const gate = new Promise<void>((resolve) => {
      releaseCleanup = resolve;
    });
    const blockingTasks = {
      async createCleanupTasks() {
        cleanupLocked();
        await gate;
      },
    } as never;
    const blockingMedia = new PrismaMediaRepository(prisma, blockingTasks);

    const cleanupPromise = blockingMedia.deleteOrphansCreatedBefore(
      [orphan.id],
      new Date(NOW.getTime() - 24 * HOUR)
    );
    await cleanupDone;

    let attachSettled = false;
    const attachPromise = prisma.momentMedia
      .create({ data: { moment_id: moment.id, media_id: orphan.id } })
      .then(
        () => {
          attachSettled = true;
          return "attached";
        },
        () => {
          attachSettled = true;
          return "failed";
        }
      );

    await new Promise((resolve) => setTimeout(resolve, 100));
    expect(attachSettled).toBe(false);

    releaseCleanup();
    await expect(cleanupPromise).resolves.toBe(1);
    await expect(attachPromise).resolves.toBe("failed");
    expect(
      await prisma.mediaObject.findUnique({ where: { id: orphan.id } })
    ).toBeNull();
    expect(
      await prisma.momentMedia.count({ where: { moment_id: moment.id } })
    ).toBe(0);
  });

  it("rolls back media deletion when cleanup-task creation fails", async () => {
    const { owner, family } = await seedBase();
    const orphan = await prisma.mediaObject.create({
      data: {
        family_id: family.id,
        uploader_id: owner.id,
        storage_path: "rollback.jpg",
        mime_type: "image/jpeg",
        size_bytes: 1024,
        created_at: hoursAgo(48),
      },
    });
    const failingTasks = {
      async createCleanupTasks() {
        throw new Error("cleanup task write failed");
      },
    } as never;
    const failingMedia = new PrismaMediaRepository(prisma, failingTasks);

    await expect(
      failingMedia.deleteOrphansCreatedBefore(
        [orphan.id],
        new Date(NOW.getTime() - 24 * HOUR)
      )
    ).rejects.toThrow("cleanup task write failed");

    expect(
      await prisma.mediaObject.findUnique({ where: { id: orphan.id } })
    ).not.toBeNull();
    expect(await prisma.familyCleanupTask.count()).toBe(0);
  });
});
