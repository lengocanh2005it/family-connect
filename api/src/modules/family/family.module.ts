import { Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { FamilyAccessPolicy } from "./application/family-access.policy.js";
import { FamilyManagementRepository } from "./application/family-management.repository.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "./application/family-management.use-cases.js";
import { FamilyRepository } from "./application/family.repository.js";
import { GetFamilyUseCase } from "./application/get-family.use-case.js";
import { PrismaFamilyRepository } from "./infrastructure/prisma-family.repository.js";
import { FamilyController } from "./presentation/family.controller.js";

@Module({
  imports: [AuthModule, PrismaModule],
  controllers: [FamilyController],
  providers: [
    FamilyAccessPolicy,
    GetFamilyUseCase,
    CreateFamilyUseCase,
    ListFamilyMembersUseCase,
    ListMyFamiliesUseCase,
    { provide: FamilyRepository, useClass: PrismaFamilyRepository },
    { provide: FamilyManagementRepository, useExisting: FamilyRepository },
  ],
  exports: [FamilyAccessPolicy],
})
export class FamilyModule {}
