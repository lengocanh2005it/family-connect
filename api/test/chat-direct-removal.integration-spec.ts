import type { Prisma } from "@prisma/client";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaTransactionRunner } from "../src/infrastructure/prisma/prisma-transaction.runner.js";
import { OpenDirectConversationUseCase } from "../src/modules/chat/application/direct-conversation.use-cases.js";
import { PrismaChatRepository } from "../src/modules/chat/infrastructure/prisma-chat.repository.js";
import { FamilyAccessPolicy } from "../src/modules/family/application/family-access.policy.js";
import { RemoveFamilyMemberUseCase } from "../src/modules/family/application/family-lifecycle.use-cases.js";
import { MembershipRevocationPort } from "../src/modules/family/application/membership-revocation.port.js";
import { MembershipRevocationCoordinator } from "../src/modules/family/infrastructure/membership-revocation.coordinator.js";
import { PrismaFamilyRepository } from "../src/modules/family/infrastructure/prisma-family.repository.js";
import { PrismaLocationShareRepository } from "../src/modules/location/infrastructure/prisma-location-share.repository.js";
import { SystemClock } from "../src/shared/clock.js";
import { NotFoundError } from "../src/shared/domain-error.js";
import type { TransactionContext } from "../src/shared/transaction-runner.js";

/** The real revocation, paused before the removal commits. */
class PausedRevocation extends MembershipRevocationPort {
  pid = 0;
  private resume!: () => void;
  private readonly resumed = new Promise<void>((r) => (this.resume = r));
  private reach!: () => void;
  readonly reached = new Promise<void>((r) => (this.reach = r));

  constructor(private readonly real: MembershipRevocationPort) {
    super();
  }

  async revoke(
    tx: TransactionContext,
    familyId: string,
    profileId: string,
    at: Date
  ) {
    await this.real.revoke(tx, familyId, profileId, at);
    const [{ pid }] = await (tx as unknown as Prisma.TransactionClient)
      .$queryRaw<[{ pid: number }]>`SELECT pg_backend_pid() AS pid`;
    this.pid = pid;
    this.reach();
    await this.resumed;
  }

  release() {
    this.resume();
  }
}

// Family lifecycle (#30) locks the Family, then the Profiles, before it makes a
// membership inactive and archives the member's DMs. Opening a DM must wait for
// those locks and re-check membership, or it reads the member as still active
// and opens a conversation with someone who is being removed (F17).
describe("Opening a DM while the peer is being removed", () => {
  const prisma = new PrismaService();
  const families = new PrismaFamilyRepository(prisma);
  const chat = new PrismaChatRepository(prisma);
  const clock = new SystemClock();
  const transactions = new PrismaTransactionRunner(prisma);
  const openDirect = new OpenDirectConversationUseCase(
    chat,
    new FamilyAccessPolicy(families)
  );
  const run = crypto.randomUUID();
  let familyId: string;
  let callerId: string;
  let peerId: string;

  beforeAll(async () => {
    await prisma.$connect();
    const profile = (name: string) =>
      prisma.profile.create({
        data: {
          email: `dm-removal-${name}-${run}@example.test`,
          password_hash: "hash",
          display_name: name,
        },
      });
    callerId = (await profile("caller")).id;
    peerId = (await profile("peer")).id;
    familyId = (
      await prisma.family.create({
        data: {
          name: "DM removal",
          family_members: {
            create: [
              { user_id: callerId, role: "OWNER" },
              { user_id: peerId, role: "MEMBER" },
            ],
          },
        },
      })
    ).id;
  });

  afterAll(async () => {
    // Guard the filters: Prisma drops an undefined one and would delete every row.
    if (familyId) await prisma.family.deleteMany({ where: { id: familyId } });
    const ids = [callerId, peerId].filter(Boolean);
    if (ids.length > 0) {
      await prisma.profile.deleteMany({ where: { id: { in: ids } } });
    }
    await prisma.$disconnect();
  });

  async function waitUntilBlockedBy(pid: number) {
    for (;;) {
      const [{ waiting }] = await prisma.$queryRaw<[{ waiting: number }]>`
        SELECT count(*)::int AS waiting FROM pg_stat_activity
        WHERE ${pid}::int = ANY(pg_blocking_pids(pid))`;
      if (waiting > 0) return;
      await new Promise((resolve) => setTimeout(resolve, 10));
    }
  }

  it("keeps the removed peer out instead of opening a DM with them", async () => {
    const { id: archivedId } = await openDirect.execute(
      callerId,
      familyId,
      peerId
    );
    const revocation = new PausedRevocation(
      new MembershipRevocationCoordinator(
        new PrismaLocationShareRepository(prisma, clock),
        chat
      )
    );
    // The Owner's real remove, holding its locks until released.
    const removal = new RemoveFamilyMemberUseCase(
      families,
      transactions,
      revocation,
      clock
    ).execute({
      profileId: callerId,
      familyId,
      targetUserId: peerId,
      requestId: crypto.randomUUID(),
    });
    await Promise.race([revocation.reached, removal]);

    const opening = openDirect.execute(callerId, familyId, peerId);
    const outcome = opening.then(
      () => "opened",
      (error: unknown) => error
    );
    // Commit the removal only once the opening waits on its locks. Ending
    // early on the outcome keeps a missing wait from hanging the test.
    await Promise.race([outcome, waitUntilBlockedBy(revocation.pid)]);
    revocation.release();
    await removal;

    expect(await outcome).toBeInstanceOf(NotFoundError);
    const conversations = await prisma.conversation.findMany({
      where: { family_id: familyId, type: "DIRECT" },
      select: {
        id: true,
        members: { select: { user_id: true, left_at: true } },
      },
    });
    expect(conversations.map((c) => c.id)).toEqual([archivedId]);
    expect(
      conversations[0]!.members.find((m) => m.user_id === peerId)!.left_at
    ).not.toBeNull();
  });
});
