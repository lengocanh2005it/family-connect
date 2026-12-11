export interface AccessIdentity {
  userId: string;
  sessionId: string;
}

/** A token that passed verification, with its `exp` claim (epoch seconds). */
export type VerifiedAccessToken = AccessIdentity & { expiresAtSeconds: number };

export abstract class AccessTokenVerifier {
  /**
   * `expiresAt` is when the access token stops being valid. A caller that keeps a
   * connection open past one request (the WebSocket gateway) must end it by then.
   */
  abstract authenticate(
    authorization?: string
  ): Promise<{ userId: string; expiresAt: Date } | null>;
}

export abstract class AccessTokenCodec {
  abstract sign(
    identity: AccessIdentity,
    issuedAt: number,
    expiresIn: number
  ): string;
  abstract verify(token: string, now: number): VerifiedAccessToken | null;
}
