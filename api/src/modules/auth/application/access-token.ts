export interface AccessIdentity {
  userId: string;
  sessionId: string;
}

/** `expiresAt` is when the access token expires; the realtime gateway closes the socket then. */
export type AuthenticatedProfile = {
  userId: string;
  sessionId: string;
  expiresAt: Date;
};

export abstract class AccessTokenVerifier {
  abstract authenticate(
    authorization?: string
  ): Promise<AuthenticatedProfile | null>;
}

export abstract class AccessTokenCodec {
  abstract sign(
    identity: AccessIdentity,
    issuedAt: number,
    expiresIn: number
  ): string;
  /** `expiresAt` is the token's `exp` claim in Unix seconds. */
  abstract verify(
    token: string,
    now: number
  ): (AccessIdentity & { expiresAt: number }) | null;
}
