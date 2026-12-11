export interface AccessIdentity {
  userId: string;
  sessionId: string;
}

/** A token that passed verification, with its `exp` claim (epoch seconds). */
export type VerifiedAccessToken = AccessIdentity & { expiresAtSeconds: number };

/** Who a valid access token speaks for, and until when. */
export type AuthenticatedAccess = AccessIdentity & { expiresAt: Date };

export abstract class AccessTokenVerifier {
  /**
   * `expiresAt` is when the access token stops being valid. A caller that keeps a
   * connection open past one request (the WebSocket gateway) must end it by then,
   * and sooner if `AuthSessionEvents` reports that `sessionId` has ended.
   */
  abstract authenticate(
    authorization?: string
  ): Promise<AuthenticatedAccess | null>;
}

export abstract class AccessTokenCodec {
  abstract sign(
    identity: AccessIdentity,
    issuedAt: number,
    expiresIn: number
  ): string;
  abstract verify(token: string, now: number): VerifiedAccessToken | null;
}
