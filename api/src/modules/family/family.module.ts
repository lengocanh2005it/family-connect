import { Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { NotificationsModule } from "../notifications/notifications.module.js";
import { Clock, SystemClock } from "../../shared/clock.js";
import { ClaimFamilyInviteUseCase } from "./application/claim-family-invite.use-case.js";
import { CreateFamilyInviteUseCase } from "./application/create-family-invite.use-case.js";
import { FamilyAccessPolicy } from "./application/family-access.policy.js";
import { FamilyInviteRepository } from "./application/family-invite.repository.js";
import { FamilyManagementRepository } from "./application/family-management.repository.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "./application/family-management.use-cases.js";
import { FamilyRepository } from "./application/family.repository.js";
import { GetFamilyUseCase } from "./application/get-family.use-case.js";
import { MemberChangesRepository } from "./application/member-changes.repository.js";
import { MembershipRevocationRegistry } from "./application/membership-revocation.js";
import { MembershipRepository } from "./application/membership.repository.js";
import {
  LeaveFamilyUseCase,
  RemoveMemberUseCase,
  TransferOwnershipUseCase,
} from "./application/membership.use-cases.js";
import { SyncFamilyMembersUseCase } from "./application/sync-members.use-case.js";
import { RevokeFamilyInviteUseCase } from "./application/revoke-family-invite.use-case.js";
import { PrismaFamilyRepository } from "./infrastructure/prisma-family.repository.js";
import { FamilyController } from "./presentation/family.controller.js";
import { InviteController } from "./presentation/invite.controller.js";

@Module({
  imports: [AuthModule, NotificationsModule, PrismaModule],
  controllers: [FamilyController, InviteController],
  providers: [
    FamilyAccessPolicy,
    GetFamilyUseCase,
    CreateFamilyUseCase,
    ListFamilyMembersUseCase,
    ListMyFamiliesUseCase,
    CreateFamilyInviteUseCase,
    SyncFamilyMembersUseCase,
    ClaimFamilyInviteUseCase,
    RevokeFamilyInviteUseCase,
    LeaveFamilyUseCase,
    TransferOwnershipUseCase,
    RemoveMemberUseCase,
    MembershipRevocationRegistry,
    { provide: Clock, useClass: SystemClock },
    { provide: FamilyRepository, useClass: PrismaFamilyRepository },
    { provide: FamilyManagementRepository, useExisting: FamilyRepository },
    { provide: FamilyInviteRepository, useExisting: FamilyRepository },
    { provide: MemberChangesRepository, useExisting: FamilyRepository },
    { provide: MembershipRepository, useExisting: FamilyRepository },
  ],
  // MembershipRevocationRegistry: modules with member data register a revocation step.
  exports: [
    FamilyAccessPolicy,
    ListMyFamiliesUseCase,
    MembershipRevocationRegistry,
  ],
})
export class FamilyModule {}
