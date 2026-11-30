export interface AuthSession {
  id: string;
  profileId: string;
  expiresAt: Date;
}

export abstract class AuthRepository {
  abstract createProfile(
    email: string,
    displayName: string,
    passwordHash: string
  ): Promise<string | null>;
  abstract findCredentials(
    email: string
  ): Promise<{ profileId: string; passwordHash: string } | null>;
  abstract createSession(
    session: AuthSession,
    tokenHash: string
  ): Promise<void>;
  abstract rotate<T>(
    tokenHash: string,
    replacementHash: string,
    issue: (session: AuthSession) => T
  ): Promise<T | null>;
  /** Returns the id of the session the token belongs to, or null for an unknown token. */
  abstract endSession(tokenHash: string): Promise<string | null>;
  abstract isActive(
    sessionId: string,
    profileId: string,
    now: Date
  ): Promise<boolean>;
}
