import { Module } from "@nestjs/common";
import { JwtModule } from "@nestjs/jwt";
import { requireEnv } from "../../infrastructure/config/require-env.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import {
  AccessTokenCodec,
  AccessTokenVerifier,
} from "./application/access-token.js";
import { AuthRepository } from "./application/auth.repository.js";
import { AuthSessionEvents } from "./application/auth-session-events.js";
import {
  LoginUseCase,
  LogoutUseCase,
  RefreshUseCase,
  RegisterUseCase,
  VerifyAccessToken,
} from "./application/auth.use-cases.js";
import {
  GetOwnProfileUseCase,
  OwnProfileRepository,
  UpdateOwnProfileUseCase,
} from "./application/own-profile.use-cases.js";
import { PasswordHasher } from "./application/password-hasher.js";
import { Argon2PasswordHasher } from "./infrastructure/argon2-password-hasher.js";
import { JwtAccessTokenCodec } from "./infrastructure/jwt-access-token.codec.js";
import { PrismaAuthRepository } from "./infrastructure/prisma-auth.repository.js";
import { AuthController } from "./presentation/auth.controller.js";
import { JwtAuthGuard } from "./presentation/jwt-auth.guard.js";
import { OwnProfileController } from "./presentation/own-profile.controller.js";

@Module({
  imports: [
    PrismaModule,
    JwtModule.registerAsync({
      useFactory: () => ({ secret: requireEnv("JWT_SECRET") }),
    }),
  ],
  controllers: [AuthController, OwnProfileController],
  providers: [
    JwtAuthGuard,
    AuthSessionEvents,
    RegisterUseCase,
    LoginUseCase,
    RefreshUseCase,
    LogoutUseCase,
    GetOwnProfileUseCase,
    UpdateOwnProfileUseCase,
    { provide: AccessTokenVerifier, useClass: VerifyAccessToken },
    { provide: AccessTokenCodec, useClass: JwtAccessTokenCodec },
    { provide: AuthRepository, useClass: PrismaAuthRepository },
    { provide: OwnProfileRepository, useExisting: AuthRepository },
    { provide: PasswordHasher, useClass: Argon2PasswordHasher },
  ],
  exports: [AccessTokenVerifier, AuthSessionEvents, JwtAuthGuard],
})
export class AuthModule {}
