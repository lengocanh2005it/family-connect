import { Injectable } from "@nestjs/common";
import { JwtService } from "@nestjs/jwt";

export interface WsIdentity {
  userId: string;
}

/**
 * Checks the access token sent in the WebSocket handshake (`Authorization: Bearer <jwt>`).
 * Header only, never a query string: query strings end up in proxy and access logs.
 * Any failure returns null, so the caller refuses the upgrade (fail closed).
 */
@Injectable()
export class WsAuthenticator {
  constructor(private readonly jwt: JwtService) {}

  async authenticate(
    authorization: string | undefined
  ): Promise<WsIdentity | null> {
    const match = /^Bearer (\S+)$/.exec(authorization ?? "");
    if (!match) return null;
    try {
      const payload = await this.jwt.verifyAsync<{ sub?: unknown }>(match[1], {
        algorithms: ["HS256"],
      });
      return typeof payload.sub === "string" && payload.sub !== ""
        ? { userId: payload.sub }
        : null;
    } catch {
      return null;
    }
  }
}
