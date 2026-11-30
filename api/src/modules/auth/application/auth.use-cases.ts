import { Injectable } from "@nestjs/common";
import { createHash, randomBytes } from "node:crypto";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  UnauthorizedError,
} from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { AccessTokenCodec, AccessTokenVerifier } from "./access-token.js";
import { SessionDisconnector } from "../../realtime/application/hint-publisher.js";
import { AuthRepository, type AuthSession } from "./auth.repository.js";
import { PasswordHasher } from "./password-hasher.js";

const SESSION_LIFETIME_MS = 30 * 24 * 60 * 60 * 1000;
const MAX_ACCESS_LIFETIME_SECONDS = 900;
const hashToken = (token: string) =>
  createHash("sha256").update(token).digest("hex");
const createRefreshToken = () => randomBytes(32).toString("base64url");

class EmailAlreadyExistsError extends ConflictError {
  override readonly code = "EMAIL_ALREADY_EXISTS";
}

function issueTokens(
  jwt: AccessTokenCodec,
  session: AuthSession,
  refreshToken: string,
  now: Date
) {
  const issuedAt = Math.floor(now.getTime() / 1000);
  const remainingSeconds =
    Math.floor(session.expiresAt.getTime() / 1000) - issuedAt;
  if (remainingSeconds <= 0) throw new UnauthorizedError();
  const expiresIn = Math.min(MAX_ACCESS_LIFETIME_SECONDS, remainingSeconds);
  const accessToken = jwt.sign(
    { userId: session.profileId, sessionId: session.id },
    issuedAt,
    expiresIn
  );
  return { accessToken, refreshToken, expiresIn };
}

@Injectable()
export class RegisterUseCase {
  constructor(
    private readonly repository: AuthRepository,
    private readonly passwords: PasswordHasher
  ) {}

  async execute(email: string, displayName: string, password: string) {
    const hash = await this.passwords.hash(password);
    const id = await this.repository.createProfile(email, displayName, hash);
    if (!id) throw new EmailAlreadyExistsError("Email already exists");
    return { id };
  }
}

@Injectable()
export class LoginUseCase {
  constructor(
    private readonly repository: AuthRepository,
    private readonly passwords: PasswordHasher,
    private readonly jwt: AccessTokenCodec,
    private readonly clock: Clock,
    private readonly ids: IdGenerator
  ) {}

  async execute(email: string, password: string) {
    const credentials = await this.repository.findCredentials(email);
    const valid = await this.passwords.verify(
      password,
      credentials?.passwordHash
    );
    if (!credentials || !valid) throw new UnauthorizedError();

    const now = this.clock.now();
    const session: AuthSession = {
      id: this.ids.next(),
      profileId: credentials.profileId,
      expiresAt: new Date(now.getTime() + SESSION_LIFETIME_MS),
    };
    const refreshToken = createRefreshToken();
    const tokens = issueTokens(this.jwt, session, refreshToken, now);
    await this.repository.createSession(session, hashToken(refreshToken));
    return tokens;
  }
}

@Injectable()
export class RefreshUseCase {
  constructor(
    private readonly repository: AuthRepository,
    private readonly jwt: AccessTokenCodec,
    private readonly clock: Clock
  ) {}

  async execute(refreshToken: string) {
    const replacement = createRefreshToken();
    const tokens = await this.repository.rotate(
      hashToken(refreshToken),
      hashToken(replacement),
      (session) => issueTokens(this.jwt, session, replacement, this.clock.now())
    );
    if (!tokens) throw new UnauthorizedError();
    return tokens;
  }
}

@Injectable()
export class LogoutUseCase {
  constructor(
    private readonly repository: AuthRepository,
    private readonly sockets: SessionDisconnector
  ) {}

  async execute(refreshToken: string) {
    const sessionId = await this.repository.endSession(hashToken(refreshToken));
    // Open WebSockets were authorized at the handshake only; close them now.
    if (sessionId) this.sockets.disconnectSession(sessionId);
  }
}

@Injectable()
export class VerifyAccessToken extends AccessTokenVerifier {
  constructor(
    private readonly repository: AuthRepository,
    private readonly jwt: AccessTokenCodec,
    private readonly clock: Clock
  ) {
    super();
  }

  async authenticate(authorization?: string) {
    const token = /^Bearer (\S+)$/.exec(authorization ?? "")?.[1];
    if (!token) return null;
    const now = this.clock.now();
    const identity = this.jwt.verify(token, Math.floor(now.getTime() / 1000));
    if (!identity) return null;
    const { userId, sessionId, expiresAt } = identity;
    return (await this.repository.isActive(sessionId, userId, now))
      ? { userId, sessionId, expiresAt: new Date(expiresAt * 1000) }
      : null;
  }
}
