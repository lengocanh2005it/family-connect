import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { PrivacyRepository } from "./application/privacy.repository.js";
import {
  GetMyPrivacyUseCase,
  RequestDataDeletionUseCase,
} from "./application/privacy.use-cases.js";
import { PrismaPrivacyRepository } from "./infrastructure/prisma-privacy.repository.js";
import { PrivacyController } from "./presentation/privacy.controller.js";

/** F22 / W3-N1. Clock and IdGenerator come from the global SharedModule. */
@Module({
  imports: [AuthModule, PrismaModule],
  controllers: [PrivacyController],
  providers: [
    GetMyPrivacyUseCase,
    RequestDataDeletionUseCase,
    { provide: PrivacyRepository, useClass: PrismaPrivacyRepository },
  ],
})
export class PrivacyModule {}
