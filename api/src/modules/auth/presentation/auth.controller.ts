import { Body, Controller, HttpCode, Post } from "@nestjs/common";
import { SkipMinimumAppVersion } from "../../../presentation/min-app-version.guard.js";
import { RateLimit } from "../../../presentation/rate-limit/rate-limit.decorator.js";
import {
  LoginUseCase,
  LogoutUseCase,
  RefreshUseCase,
  RegisterUseCase,
} from "../application/auth.use-cases.js";
import { ApiAuthContract, AuthOperation } from "./auth.openapi.js";
import {
  LoginRequestDto,
  RefreshTokenRequestDto,
  RegisterRequestDto,
} from "./dto/auth.dto.js";

@ApiAuthContract()
@Controller("auth")
export class AuthController {
  constructor(
    private readonly registerProfile: RegisterUseCase,
    private readonly startSession: LoginUseCase,
    private readonly refreshSession: RefreshUseCase,
    private readonly endSession: LogoutUseCase
  ) {}

  @Post("register")
  @AuthOperation.register
  @RateLimit("register-ip")
  register(@Body() input: RegisterRequestDto) {
    return this.registerProfile.execute(
      input.email,
      input.displayName,
      input.password
    );
  }

  @Post("login")
  @HttpCode(200)
  @AuthOperation.login
  @RateLimit("login-ip", "login-email")
  login(@Body() input: LoginRequestDto) {
    return this.startSession.execute(input.email, input.password);
  }

  @Post("refresh")
  @HttpCode(200)
  @AuthOperation.refresh
  @SkipMinimumAppVersion
  refresh(@Body() input: RefreshTokenRequestDto) {
    return this.refreshSession.execute(input.refreshToken);
  }

  @Post("logout")
  @HttpCode(204)
  @AuthOperation.logout
  @SkipMinimumAppVersion
  logout(@Body() input: RefreshTokenRequestDto) {
    return this.endSession.execute(input.refreshToken);
  }
}
