import {
  CanActivate,
  ExecutionContext,
  Injectable,
  UnauthorizedException,
} from "@nestjs/common";
import { AccessTokenVerifier } from "../application/access-token.js";

type AuthenticatedRequest = {
  headers: { authorization?: string };
  userId: string;
};

@Injectable()
export class JwtAuthGuard implements CanActivate {
  constructor(private readonly verifier: AccessTokenVerifier) {}

  async canActivate(context: ExecutionContext): Promise<boolean> {
    const request = context.switchToHttp().getRequest<AuthenticatedRequest>();
    const identity = await this.verifier.authenticate(
      request.headers.authorization
    );
    if (!identity) throw new UnauthorizedException();
    request.userId = identity.userId;
    return true;
  }
}
