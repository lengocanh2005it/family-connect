export interface AccessIdentity {
  userId: string;
  sessionId: string;
}

export abstract class AccessTokenVerifier {
  abstract authenticate(
    authorization?: string
  ): Promise<{ userId: string } | null>;
}

export abstract class AccessTokenCodec {
  abstract sign(
    identity: AccessIdentity,
    issuedAt: number,
    expiresIn: number
  ): string;
  abstract verify(token: string, now: number): AccessIdentity | null;
}
