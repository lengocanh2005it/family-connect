import type { Prisma } from "@prisma/client";
import type { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { PrismaMomentCommentRepository } from "./prisma-moment-comment.repository.js";
import type { ReactionType } from "../domain/reaction.js";
import { PrismaMomentRepository } from "./prisma-moment.repository.js";

type MembershipRow = {
  family_id: string;
  user_id: string;
  status: "ACTIVE" | "INACTIVE";
};

type MomentRow = {
  id: string;
  family_id: string;
  author_id: string;
  request_id: string;
  caption: string | null;
  place_label: string | null;
  lat: number | null;
  lon: number | null;
  moment_at: Date;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
  author: { id: string; display_name: string; avatar_path: string | null };
  media: Array<{
    sort_order: number;
    media: { id: string; mime_type: string; size_bytes: number };
  }>;
  reactions: Array<{ user_id: string; type: ReactionType }>;
  _count: { comments: number };
};

type CommentRow = {
  id: string;
  moment_id: string;
  author_id: string;
  body: string;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
  author: { id: string; display_name: string; avatar_path: string | null };
};

function matchesFamilyFilter(
  familyFilter: Prisma.FamilyWhereInput | undefined,
  familyId: string,
  memberships: MembershipRow[]
): boolean {
  if (!familyFilter) return true;
  const some = familyFilter.family_members?.some;
  if (!some) return true;
  return memberships.some(
    (m) =>
      m.family_id === familyId &&
      (some.user_id === undefined || m.user_id === some.user_id) &&
      (some.status === undefined || m.status === some.status)
  );
}

describe("Production Prisma Moment & Comment repository membership predicates", () => {
  const familyA = "11111111-1111-4111-8111-111111111111";
  const authorId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
  const outsiderId = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
  const inactiveMemberId = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";
  const momentId = "22222222-2222-4222-8222-222222222222";
  const commentId = "33333333-3333-4333-8333-333333333333";
  const now = new Date("2026-12-02T10:00:00.000Z");

  const memberships: MembershipRow[] = [
    { family_id: familyA, user_id: authorId, status: "ACTIVE" },
    { family_id: familyA, user_id: inactiveMemberId, status: "INACTIVE" },
  ];

  const moments: MomentRow[] = [
    {
      id: momentId,
      family_id: familyA,
      author_id: authorId,
      request_id: "12345678-1234-4123-8123-123456789001",
      caption: "Family moment",
      place_label: null,
      lat: null,
      lon: null,
      moment_at: now,
      created_at: now,
      updated_at: now,
      deleted_at: null,
      author: { id: authorId, display_name: "Author", avatar_path: null },
      media: [],
      reactions: [{ user_id: authorId, type: "LOVE" }],
      _count: { comments: 1 },
    },
  ];

  const comments: CommentRow[] = [
    {
      id: commentId,
      moment_id: momentId,
      author_id: authorId,
      body: "Family comment",
      created_at: now,
      updated_at: now,
      deleted_at: null,
      author: { id: authorId, display_name: "Author", avatar_path: null },
    },
  ];

  function createPrismaStub(): PrismaService {
    return {
      moment: {
        findFirst: async (args: { where?: Prisma.MomentWhereInput }) => {
          const where = args.where ?? {};
          return (
            moments.find((m) => {
              if (where.id !== undefined && m.id !== where.id) return false;
              if (
                where.deleted_at !== undefined &&
                m.deleted_at !== where.deleted_at
              ) {
                return false;
              }
              return matchesFamilyFilter(
                where.family,
                m.family_id,
                memberships
              );
            }) ?? null
          );
        },
      },
      momentComment: {
        findFirst: async (args: { where?: Prisma.MomentCommentWhereInput }) => {
          const where = args.where ?? {};
          const found = comments.find((c) => {
            if (where.id !== undefined && c.id !== where.id) return false;
            if (
              where.deleted_at !== undefined &&
              c.deleted_at !== where.deleted_at
            ) {
              return false;
            }
            const parentMoment = moments.find((m) => m.id === c.moment_id);
            if (!parentMoment) return false;
            if (
              where.moment?.deleted_at !== undefined &&
              parentMoment.deleted_at !== where.moment.deleted_at
            ) {
              return false;
            }
            return matchesFamilyFilter(
              where.moment?.family,
              parentMoment.family_id,
              memberships
            );
          });
          if (!found) return null;
          const parentMoment = moments.find((m) => m.id === found.moment_id)!;
          return {
            ...found,
            moment: { family_id: parentMoment.family_id },
          };
        },
      },
    } as unknown as PrismaService;
  }

  it("PrismaMomentRepository.findByIdForActiveMember returns moment for active member and null for outsider or inactive member", async () => {
    const repo = new PrismaMomentRepository(createPrismaStub());

    const forMember = await repo.findByIdForActiveMember(momentId, authorId);
    expect(forMember?.id).toBe(momentId);
    expect(forMember?.reactionCounts.LOVE).toBe(1);
    expect(forMember?.myReaction).toBe("LOVE");

    const forOutsider = await repo.findByIdForActiveMember(
      momentId,
      outsiderId
    );
    expect(forOutsider).toBeNull();

    const forInactive = await repo.findByIdForActiveMember(
      momentId,
      inactiveMemberId
    );
    expect(forInactive).toBeNull();
  });

  it("PrismaMomentCommentRepository.findByIdForActiveMember returns comment for active member and null for outsider or inactive member", async () => {
    const repo = new PrismaMomentCommentRepository(createPrismaStub());

    const forMember = await repo.findByIdForActiveMember(commentId, authorId);
    expect(forMember?.id).toBe(commentId);
    expect(forMember?.familyId).toBe(familyA);

    const forOutsider = await repo.findByIdForActiveMember(
      commentId,
      outsiderId
    );
    expect(forOutsider).toBeNull();

    const forInactive = await repo.findByIdForActiveMember(
      commentId,
      inactiveMemberId
    );
    expect(forInactive).toBeNull();
  });
});
