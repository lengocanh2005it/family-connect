import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaRetentionStore } from "../src/modules/retention/infrastructure/prisma-retention.store.js";
import { RunRetentionUseCase } from "../src/modules/retention/application/run-retention.use-case.js";
import { SYNC_CURSOR_MAX_AGE_MS } from "../src/shared/sync-cursor.js";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;

// The job runs against real PostgreSQL with a fake clock. Rows are backdated
// relative to `now`, then the clock moves forward past each rule's age.
// Assertions look only at this suite's rows: the job is global by design.
describe("Retention job (W3-N3) with PostgreSQL", () => {
  const prisma = new PrismaService();
  const start = new Date();
  let now = start;
  const job = new RunRetentionUseCase(new PrismaRetentionStore(prisma), {
    now: () => now,
  });
  const ago = (ms: number) => new Date(start.getTime() - ms);
  let profileId: string;
  let familyId: string;

  beforeAll(async () => {
    await prisma.$connect();
    profileId = (
      await prisma.profile.create({
        data: {
          email: `retention-${crypto.randomUUID()}@example.test`,
          password_hash: "test-only-hash",
          display_name: "Retention",
        },
      })
    ).id;
    familyId = (await prisma.family.create({ data: { name: "Retention" } })).id;
  });

  afterEach(() => {
    now = start;
  });

  afterAll(async () => {
    await prisma.family.deleteMany({ where: { id: familyId } });
    await prisma.profile.deleteMany({ where: { id: profileId } });
    await prisma.$disconnect();
  });

  async function share(data: { expires_at: Date; revoked_at?: Date }) {
    return prisma.locationShare.create({
      data: {
        family_id: familyId,
        owner_user_id: profileId,
        command_id: crypto.randomUUID(),
        ...data,
      },
    });
  }

  async function sample(shareId: string, receivedAt: Date) {
    return prisma.locationSample.create({
      data: {
        share_id: shareId,
        client_sample_id: crypto.randomUUID(),
        seq: 0,
        lat: 10.77,
        lon: 106.7,
        accuracy_m: 10,
        captured_at: receivedAt,
        received_at: receivedAt,
      },
    });
  }

  const exists = {
    sample: (id: string) => prisma.locationSample.count({ where: { id } }),
    share: (id: string) => prisma.locationShare.count({ where: { id } }),
    invite: (id: string) => prisma.familyInvite.count({ where: { id } }),
    session: (id: string) => prisma.authSession.count({ where: { id } }),
    notification: (id: string) => prisma.notification.count({ where: { id } }),
  };

  it("deletes location samples once they are 24 hours old", async () => {
    const active = await share({ expires_at: new Date(start.getTime() + DAY) });
    const old = await sample(active.id, ago(23 * HOUR));
    const fresh = await sample(active.id, ago(HOUR));

    await job.execute();
    expect(await exists.sample(old.id)).toBe(1);

    now = new Date(start.getTime() + 2 * HOUR);
    await job.execute();
    expect(await exists.sample(old.id)).toBe(0);
    expect(await exists.sample(fresh.id)).toBe(1);
    expect(await exists.share(active.id)).toBe(1);
  });

  it("deletes shares stopped or expired more than 24 hours ago, with their samples", async () => {
    const stopped = await share({
      expires_at: new Date(start.getTime() + DAY),
      revoked_at: ago(25 * HOUR),
    });
    const stoppedSample = await sample(stopped.id, ago(25 * HOUR));
    const expired = await share({ expires_at: ago(25 * HOUR) });
    const recent = await share({ expires_at: ago(HOUR) });

    await job.execute();

    expect(await exists.share(stopped.id)).toBe(0);
    expect(await exists.sample(stoppedSample.id)).toBe(0);
    expect(await exists.share(expired.id)).toBe(0);
    expect(await exists.share(recent.id)).toBe(1);
  });

  it("deletes invites expired, used or revoked more than 7 days ago", async () => {
    const invite = (data: object) =>
      prisma.familyInvite.create({
        data: {
          family_id: familyId,
          created_by: profileId,
          token_hash: crypto.randomUUID(),
          expires_at: new Date(start.getTime() + HOUR),
          ...data,
        },
      });
    const expired = await invite({ expires_at: ago(8 * DAY) });
    const used = await invite({ used_at: ago(8 * DAY) });
    const revoked = await invite({ revoked_at: ago(8 * DAY) });
    const recentlyUsed = await invite({ used_at: ago(6 * DAY) });
    const live = await invite({});

    await job.execute();

    for (const gone of [expired, used, revoked]) {
      expect(await exists.invite(gone.id)).toBe(0);
    }
    expect(await exists.invite(recentlyUsed.id)).toBe(1);
    expect(await exists.invite(live.id)).toBe(1);
  });

  it("deletes Auth Sessions ended or expired more than 7 days ago, with their refresh tokens", async () => {
    const session = (data: object) =>
      prisma.authSession.create({
        data: {
          profile_id: profileId,
          expires_at: new Date(start.getTime() + DAY),
          ...data,
        },
      });
    const ended = await session({ ended_at: ago(8 * DAY) });
    await prisma.refreshToken.create({
      data: { session_id: ended.id, token_hash: crypto.randomUUID() },
    });
    const expired = await session({ expires_at: ago(8 * DAY) });
    const recentlyEnded = await session({ ended_at: ago(DAY) });
    const live = await session({});

    await job.execute();

    expect(await exists.session(ended.id)).toBe(0);
    expect(
      await prisma.refreshToken.count({ where: { session_id: ended.id } })
    ).toBe(0);
    expect(await exists.session(expired.id)).toBe(0);
    expect(await exists.session(recentlyEnded.id)).toBe(1);
    expect(await exists.session(live.id)).toBe(1);
  });

  it("keeps notification tombstones until no accepted sync cursor can still need them", async () => {
    const notification = (deleted: boolean) =>
      prisma.notification.create({
        data: {
          recipient_id: profileId,
          family_id: familyId,
          event_type: "MEMBER_JOINED",
          entity_type: "PROFILE",
          entity_id: profileId,
          latest_at: start,
          deleted_at: deleted ? start : null,
        },
      });
    const tombstone = await notification(true);
    const live = await notification(false);

    now = new Date(start.getTime() + SYNC_CURSOR_MAX_AGE_MS);
    await job.execute();
    expect(await exists.notification(tombstone.id)).toBe(1);

    now = new Date(start.getTime() + SYNC_CURSOR_MAX_AGE_MS + DAY + HOUR);
    await job.execute();
    expect(await exists.notification(tombstone.id)).toBe(0);
    expect(await exists.notification(live.id)).toBe(1);
  });

  it("only counts in a dry run", async () => {
    const active = await share({ expires_at: new Date(start.getTime() + DAY) });
    const old = await sample(active.id, ago(25 * HOUR));

    const report = await job.execute({ dryRun: true });

    expect(report["location-samples"]).toBeGreaterThanOrEqual(1);
    expect(await exists.sample(old.id)).toBe(1);
    await job.execute();
    expect(await exists.sample(old.id)).toBe(0);
  });
});
