import { Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { Clock, SystemClock } from "../../shared/clock.js";
import { ClaimFamilyInviteUseCase } from "./application/claim-family-invite.use-case.js";
import { CreateFamilyInviteUseCase } from "./application/create-family-invite.use-case.js";
import { FamilyAccessPolicy } from "./application/family-access.policy.js";
import { FamilyInviteRepository } from "./application/family-invite.repository.js";
import { FamilyLifecycleRepository } from "./application/family-lifecycle.repository.js";
import {
  DissolveFamilyUseCase,
  LeaveFamilyUseCase,
  RemoveFamilyMemberUseCase,
} from "./application/family-lifecycle.use-cases.js";
import { FamilyManagementRepository } from "./application/family-management.repository.js";
import { MembershipRevocationPort } from "./application/membership-revocation.port.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "./application/family-management.use-cases.js";
import { FamilyRepository } from "./application/family.repository.js";
import { GetFamilyUseCase } from "./application/get-family.use-case.js";
import { PrismaFamilyRepository } from "./infrastructure/prisma-family.repository.js";
import { PrismaMembershipRevocation } from "./infrastructure/prisma-membership-revocation.js";
import { FamilyController } from "./presentation/family.controller.js";
import { InvitesController } from "./presentation/invites.controller.js";

@Module({
  imports: [AuthModule, PrismaModule],
  controllers: [FamilyController, InvitesController],
  providers: [
    FamilyAccessPolicy,
    GetFamilyUseCase,
    CreateFamilyUseCase,
    ListFamilyMembersUseCase,
    ListMyFamiliesUseCase,
    CreateFamilyInviteUseCase,
    ClaimFamilyInviteUseCase,
    LeaveFamilyUseCase,
    DissolveFamilyUseCase,
    RemoveFamilyMemberUseCase,
    { provide: Clock, useClass: SystemClock },
    { provide: FamilyRepository, useClass: PrismaFamilyRepository },
    { provide: FamilyManagementRepository, useExisting: FamilyRepository },
    { provide: FamilyInviteRepository, useExisting: FamilyRepository },
    { provide: FamilyLifecycleRepository, useExisting: FamilyRepository },
    { provide: MembershipRevocationPort, useClass: PrismaMembershipRevocation },
  ],
  exports: [FamilyAccessPolicy, FamilyLifecycleRepository],
})
export class FamilyModule {}
