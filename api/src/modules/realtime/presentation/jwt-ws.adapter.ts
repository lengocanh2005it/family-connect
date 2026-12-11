import { INestApplicationContext } from "@nestjs/common";
import { WsAdapter } from "@nestjs/platform-ws";
import type { IncomingMessage } from "node:http";
import type {
  AccessTokenVerifier,
  AuthenticatedAccess,
} from "../../auth/application/access-token.js";

/**
 * The identity checked during the handshake, read back by the gateway on connect.
 * The gateway closes the socket at `expiresAt`, the access token's deadline, or
 * as soon as the Auth Session `sessionId` is signed out.
 */
export type AuthenticatedRequest = IncomingMessage & {
  identity?: AuthenticatedAccess;
};

type VerifyInfo = { req: AuthenticatedRequest };
type VerifyCallback = (ok: boolean, code?: number, message?: string) => void;

/**
 * Checks the JWT before the HTTP upgrade completes, so a bad token gets a plain `401`
 * and never becomes an open socket. Gateways cannot do this themselves: their options
 * are static decorator metadata with no access to Nest's DI container.
 */
export class JwtWsAdapter extends WsAdapter {
  constructor(
    app: INestApplicationContext,
    private readonly authenticator: AccessTokenVerifier
  ) {
    super(app);
  }

  override create(port: number, options?: Record<string, unknown>) {
    return super.create(port, {
      ...options,
      verifyClient: (info: VerifyInfo, done: VerifyCallback) => {
        this.authenticator.authenticate(info.req.headers.authorization).then(
          (identity) => {
            if (!identity) return done(false, 401, "Unauthorized");
            info.req.identity = identity;
            done(true);
          },
          () => done(false, 401, "Unauthorized")
        );
      },
    });
  }
}
