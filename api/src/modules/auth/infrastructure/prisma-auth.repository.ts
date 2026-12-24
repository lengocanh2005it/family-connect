import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { Clock } from "../../../shared/clock.js";
import { avatarVersion } from "../../../shared/avatar-version.js";
import {
  TransactionRunner,
  type TransactionOptions,
} from "../../../shared/transaction-runner.js";
import {
  AuthRepository,
  type AuthSession,
} from "../application/auth.repository.js";
import type {
  OwnProfile,
  OwnProfileRepository,
} from "../application/own-profile.use-cases.js";

const profileFields = {
  id: true,
  email: true,
  display_name: true,
  avatar_path: true,
} as const;

function toOwnProfile(
  profile: Prisma.ProfileGetPayload<{ select: typeof profileFields }>
): OwnProfile {
  return {
    id: profile.id,
    email: profile.email,
    displayName: profile.display_name,
    avatarVersion: avatarVersion(profile.avatar_path),
  };
}

const sessionTransaction: TransactionOptions = {
  isolationLevel: "ReadCommitted",
};

@Injectable()
export class PrismaAuthRepository
  extends AuthRepository
  implements OwnProfileRepository
{
  constructor(
    private readonly prisma: PrismaService,
    private readonly clock: Clock,
    private readonly transactions: TransactionRunner
  ) {
    super();
  }

  async createProfile(
    email: string,
    displayName: string,
    passwordHash: string
  ) {
    try {
      const profile = await this.prisma.profile.create({
        data: { email, display_name: displayName, password_hash: passwordHash },
        select: { id: true },
      });
      return profile.id;
    } catch (error) {
      if (
        error instanceof Prisma.PrismaClientKnownRequestError &&
        error.code === "P2002"
      ) {
        return null;
      }
      throw error;
    }
  }

  async findCredentials(email: string) {
    const profile = await this.prisma.profile.findUnique({
      where: { email },
      select: { id: true, password_hash: true },
    });
    return (
      profile && { profileId: profile.id, passwordHash: profile.password_hash }
    );
  }

  async findProfile(profileId: string) {
    const profile = await this.prisma.profile.findUnique({
      where: { id: profileId },
      select: profileFields,
    });
    return profile && toOwnProfile(profile);
  }

  async updateDisplayName(profileId: string, displayName: string) {
    try {
      const profile = await this.prisma.profile.update({
        where: { id: profileId },
        data: { display_name: displayName },
        select: profileFields,
      });
      return toOwnProfile(profile);
    } catch (error) {
      if (
        error instanceof Prisma.PrismaClientKnownRequestError &&
        error.code === "P2025"
      )
        return null;
      throw error;
    }
  }

  async createSession(session: AuthSession, tokenHash: string) {
    await this.prisma.authSession.create({
      data: {
        id: session.id,
        profile_id: session.profileId,
        expires_at: session.expiresAt,
        refresh_tokens: { create: { token_hash: tokenHash } },
      },
    });
  }

  async rotate<T>(
    tokenHash: string,
    replacementHash: string,
    issue: (session: AuthSession) => T
  ) {
    return this.transactions.run(async (context) => {
      const tx = context as unknown as Prisma.TransactionClient;
      const sessionId = await this.lockSession(tx, tokenHash);
      if (!sessionId) return null;

      const token = await tx.refreshToken.findUnique({
        where: { token_hash: tokenHash },
        include: { session: true },
      });
      const now = this.clock.now();
      if (
        !token ||
        token.rotated_at ||
        token.session.ended_at ||
        token.session.expires_at <= now
      )
        return null;
      const result = issue({
        id: sessionId,
        profileId: token.session.profile_id,
        expiresAt: token.session.expires_at,
      });
      await tx.refreshToken.update({
        where: { id: token.id },
        data: { rotated_at: now },
      });
      await tx.refreshToken.create({
        data: { session_id: sessionId, token_hash: replacementHash },
      });
      return result;
    }, sessionTransaction);
  }

  async endSession(tokenHash: string) {
    return this.transactions.run(async (context) => {
      const tx = context as unknown as Prisma.TransactionClient;
      const sessionId = await this.lockSession(tx, tokenHash);
      if (!sessionId) return null;
      const now = this.clock.now();
      const { count } = await tx.authSession.updateMany({
        where: { id: sessionId, ended_at: null, expires_at: { gt: now } },
        data: { ended_at: now },
      });
      return count > 0 ? sessionId : null;
    }, sessionTransaction);
  }

  async isActive(sessionId: string, profileId: string, now: Date) {
    return (
      (await this.prisma.authSession.count({
        where: {
          id: sessionId,
          profile_id: profileId,
          ended_at: null,
          expires_at: { gt: now },
        },
      })) > 0
    );
  }

  private async lockSession(tx: Prisma.TransactionClient, tokenHash: string) {
    const token = await tx.refreshToken.findUnique({
      where: { token_hash: tokenHash },
      select: { session_id: true },
    });
    if (!token) return null;

    // Refresh reads mutable token state only after it holds the same lock as logout.
    const [session] = await tx.$queryRaw<{ id: string }[]>`
      SELECT id FROM auth_sessions WHERE id = ${token.session_id}::uuid FOR UPDATE
    `;
    return session?.id ?? null;
  }
}
