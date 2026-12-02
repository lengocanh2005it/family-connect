import { Logger } from "@nestjs/common";
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaTransactionRunner } from "../src/infrastructure/prisma/prisma-transaction.runner.js";

describe("PostgreSQL transaction runner", () => {
  const prisma = new PrismaService();
  const runner = new PrismaTransactionRunner(prisma);
  const email = `tx-${crypto.randomUUID()}@example.test`;

  beforeAll(async () => {
    await prisma.$connect();
  });
  afterAll(async () => {
    await prisma.profile.deleteMany({ where: { email } });
    await prisma.profile.deleteMany({ where: { email: `${email}-rollback` } });
    await prisma.$disconnect();
  });

  it("has the foundation and Auth Session tables with expected constraints", async () => {
    const tables = await prisma.$queryRaw<{ table_name: string }[]>`
      SELECT table_name FROM information_schema.tables
      WHERE table_schema = 'public' AND table_name IN
        ('profiles', 'auth_sessions', 'refresh_tokens', 'families', 'family_members', 'family_invites')`;
    expect(tables.map((row) => row.table_name).sort()).toEqual([
      "auth_sessions",
      "families",
      "family_invites",
      "family_members",
      "profiles",
      "refresh_tokens",
    ]);

    const constraints = await prisma.$queryRaw<
      { table_name: string; constraint_name: string; constraint_type: string }[]
    >`
      SELECT tc.table_name, tc.constraint_name, tc.constraint_type
      FROM information_schema.table_constraints tc
      WHERE tc.table_schema = 'public'
        AND tc.table_name IN
          ('profiles', 'auth_sessions', 'refresh_tokens', 'families', 'family_members', 'family_invites')
        AND tc.constraint_type IN ('PRIMARY KEY', 'FOREIGN KEY', 'UNIQUE')`;

    const hasConstraint = (
      table: string,
      type: string,
      name: string
    ): boolean =>
      constraints.some(
        (row) =>
          row.table_name === table &&
          row.constraint_type === type &&
          row.constraint_name === name
      );

    expect(hasConstraint("profiles", "PRIMARY KEY", "profiles_pkey")).toBe(
      true
    );
    expect(
      hasConstraint("refresh_tokens", "PRIMARY KEY", "refresh_tokens_pkey")
    ).toBe(true);
    expect(
      hasConstraint("family_members", "PRIMARY KEY", "family_members_pkey")
    ).toBe(true);
    expect(
      hasConstraint("family_invites", "PRIMARY KEY", "family_invites_pkey")
    ).toBe(true);
    expect(
      hasConstraint(
        "refresh_tokens",
        "FOREIGN KEY",
        "refresh_tokens_session_id_fkey"
      )
    ).toBe(true);
    expect(
      hasConstraint(
        "auth_sessions",
        "FOREIGN KEY",
        "auth_sessions_profile_id_fkey"
      )
    ).toBe(true);
    expect(
      hasConstraint(
        "family_members",
        "FOREIGN KEY",
        "family_members_family_id_fkey"
      )
    ).toBe(true);
    expect(
      hasConstraint(
        "family_members",
        "FOREIGN KEY",
        "family_members_user_id_fkey"
      )
    ).toBe(true);
    expect(
      hasConstraint(
        "family_invites",
        "FOREIGN KEY",
        "family_invites_family_id_fkey"
      )
    ).toBe(true);
    expect(
      hasConstraint(
        "family_invites",
        "FOREIGN KEY",
        "family_invites_created_by_fkey"
      )
    ).toBe(true);

    const deleteRules = await prisma.$queryRaw<
      { constraint_name: string; delete_rule: string }[]
    >`
      SELECT rc.constraint_name, rc.delete_rule
      FROM information_schema.referential_constraints rc
      JOIN information_schema.table_constraints tc
        ON tc.constraint_name = rc.constraint_name AND tc.table_schema = rc.constraint_schema
      WHERE tc.table_schema = 'public'
        AND tc.table_name IN
          ('auth_sessions', 'refresh_tokens', 'family_members', 'family_invites')
        AND tc.constraint_type = 'FOREIGN KEY'`;
    expect(deleteRules.length).toBeGreaterThanOrEqual(7);
    const inviteProfileLinks = deleteRules
      .filter((row) => row.delete_rule === "SET NULL")
      .map((row) => row.constraint_name)
      .sort();
    expect(inviteProfileLinks).toEqual([
      "family_invites_claimed_by_fkey",
      "family_invites_created_by_fkey",
    ]);
    expect(
      deleteRules.every(
        ({ delete_rule }) =>
          delete_rule === "CASCADE" || delete_rule === "SET NULL"
      )
    ).toBe(true);

    const indexes = await prisma.$queryRaw<
      { tablename: string; indexdef: string }[]
    >`
      SELECT tablename, indexdef FROM pg_indexes
      WHERE schemaname = 'public'
        AND tablename IN ('refresh_tokens', 'family_invites')`;
    expect(
      indexes.some(
        (row) =>
          row.tablename === "refresh_tokens" &&
          row.indexdef.includes("UNIQUE") &&
          row.indexdef.includes("(token_hash)")
      )
    ).toBe(true);
    expect(
      indexes.some(
        (row) =>
          row.tablename === "family_invites" &&
          row.indexdef.includes("UNIQUE") &&
          row.indexdef.includes("(token_hash)")
      )
    ).toBe(true);
    expect(
      indexes.some(
        (row) =>
          row.tablename === "refresh_tokens" &&
          row.indexdef.includes("(session_id)")
      )
    ).toBe(true);
    expect(
      indexes.some(
        (row) =>
          row.tablename === "family_invites" &&
          row.indexdef.includes("(family_id)")
      )
    ).toBe(true);
  });

  it("commits successful work and rolls back thrown work", async () => {
    await runner.run(async (tx) =>
      (tx as typeof prisma).profile.create({
        data: { email, password_hash: "hash", display_name: "test" },
      })
    );
    expect(await prisma.profile.count({ where: { email } })).toBe(1);
    await expect(
      runner.run(async (tx) => {
        await (tx as typeof prisma).profile.create({
          data: {
            email: `${email}-rollback`,
            password_hash: "hash",
            display_name: "test",
          },
        });
        throw new Error("rollback");
      })
    ).rejects.toThrow("rollback");
    expect(
      await prisma.profile.count({ where: { email: `${email}-rollback` } })
    ).toBe(0);
  });

  describe("afterCommit", () => {
    const committedEmail = `${email}-after-commit`;
    afterAll(() =>
      prisma.profile.deleteMany({
        where: { email: { startsWith: committedEmail } },
      })
    );

    it("runs a callback only after the work has finished and committed", async () => {
      const events: string[] = [];
      await runner.run(async (tx) => {
        runner.afterCommit(tx, () => events.push("callback"), "test.event");
        // More work after registering: the callback must still wait for it.
        await (tx as typeof prisma).profile.create({
          data: {
            email: committedEmail,
            password_hash: "hash",
            display_name: "test",
          },
        });
        events.push("work done");
      });
      expect(events).toEqual(["work done", "callback"]);
      expect(
        await prisma.profile.count({ where: { email: committedEmail } })
      ).toBe(1);
    });

    it("never runs the callback of a rolled back transaction", async () => {
      let calls = 0;
      await expect(
        runner.run(async (tx) => {
          runner.afterCommit(tx, () => calls++, "test.event");
          throw new Error("rollback");
        })
      ).rejects.toThrow("rollback");
      expect(calls).toBe(0);
    });

    it("runs at once without a transaction", () => {
      let calls = 0;
      runner.afterCommit(undefined, () => calls++, "test.event");
      expect(calls).toBe(1);
    });

    describe("a callback that throws", () => {
      const logged: string[] = [];
      const capture = (message: unknown) => {
        logged.push(String(message));
      };
      beforeEach(() => {
        logged.length = 0;
        Logger.overrideLogger({
          log: () => undefined,
          error: capture,
          warn: () => undefined,
        });
      });
      afterEach(() => Logger.overrideLogger(true));

      const failing = () => {
        throw new Error("secret payload 10.77,106.7");
      };

      it("never fails the committed work, and the next callback still runs", async () => {
        let after = 0;
        const result = await runner.run(async (tx) => {
          runner.afterCommit(tx, failing, "notification.created");
          runner.afterCommit(tx, () => after++, "message.created");
          return "committed";
        });

        expect(result).toBe("committed");
        expect(after).toBe(1);
        // The event type is logged, never the error text or a payload.
        expect(logged).toEqual([
          expect.stringContaining("notification.created"),
        ]);
        expect(logged.join()).not.toContain("secret payload");
      });

      it("is caught and logged without a transaction too", () => {
        expect(() =>
          runner.afterCommit(undefined, failing, "notification.created")
        ).not.toThrow();
        expect(logged).toEqual([
          expect.stringContaining("notification.created"),
        ]);
      });
    });
  });
});
