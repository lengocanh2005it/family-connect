import { Injectable } from "@nestjs/common";
import { JwtService } from "@nestjs/jwt";
import { isUUID } from "class-validator";
import {
  AccessTokenCodec,
  type AccessIdentity,
} from "../application/access-token.js";

@Injectable()
export class JwtAccessTokenCodec extends AccessTokenCodec {
  constructor(private readonly jwt: JwtService) {
    super();
  }

  sign(identity: AccessIdentity, issuedAt: number, expiresIn: number) {
    return this.jwt.sign(
      {
        sub: identity.userId,
        sid: identity.sessionId,
        iat: issuedAt,
        exp: issuedAt + expiresIn,
      },
      { algorithm: "HS256" }
    );
  }

  verify(token: string, now: number) {
    try {
      const { sub, sid, exp } = this.jwt.verify<{
        sub?: unknown;
        sid?: unknown;
        exp?: unknown;
      }>(token, { algorithms: ["HS256"], clockTimestamp: now });
      return typeof sub === "string" &&
        isUUID(sub, "4") &&
        typeof sid === "string" &&
        isUUID(sid, "4") &&
        typeof exp === "number" &&
        Number.isSafeInteger(exp)
        ? { userId: sub, sessionId: sid, expiresAtSeconds: exp }
        : null;
    } catch {
      return null;
    }
  }
}
