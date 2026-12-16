import { forwardRef, Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { ChatModule } from "../chat/chat.module.js";
import { LocationModule } from "../location/location.module.js";
import { NotificationsModule } from "../notifications/notifications.module.js";
import { RealtimeModule } from "../realtime/realtime.module.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { Clock, SystemClock } from "../../shared/clock.js";
import { ClaimFamilyInviteUseCase } from "./application/claim-family-invite.use-case.js";
import { PreviewFamilyInviteUseCase } from "./application/preview-family-invite.use-case.js";
import { CreateFamilyInviteUseCase } from "./application/create-family-invite.use-case.js";
import {
  ListFamilyInvitesUseCase,
  RevokeFamilyInviteUseCase,
} from "./application/list-revoke-family-invites.use-case.js";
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
import { MembershipReactivationPort } from "./application/membership-reactivation.port.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "./application/family-management.use-cases.js";
import { FamilyRepository } from "./application/family.repository.js";
import { GetFamilyUseCase } from "./application/get-family.use-case.js";
import {
  ClearMemberStatusUseCase,
  SetMemberStatusUseCase,
} from "./application/member-status.use-cases.js";
import { ActiveMembershipReader } from "./application/active-membership.reader.js";
import { MemberChangesRepository } from "./application/member-changes.repository.js";
import { SyncMembersUseCase } from "./application/sync-members.use-case.js";
import { PrismaFamilyRepository } from "./infrastructure/prisma-family.repository.js";
import { MembershipRevocationCoordinator } from "./infrastructure/membership-revocation.coordinator.js";
import { PrismaActiveMembershipReader } from "./infrastructure/prisma-active-membership.reader.js";
import { PrismaMemberChangesRepository } from "./infrastructure/prisma-member-changes.repository.js";
import { FamilyController } from "./presentation/family.controller.js";
import { InvitesController } from "./presentation/invites.controller.js";
import { MemberChangesController } from "./presentation/member-changes.controller.js";

@Module({
  // Location/Chat/Realtime import FamilyModule for FamilyAccessPolicy; forwardRef breaks the cycle.
  imports: [
    AuthModule,
    PrismaModule,
    forwardRef(() => LocationModule),
    forwardRef(() => ChatModule),
    NotificationsModule,
    forwardRef(() => RealtimeModule),
  ],
  controllers: [FamilyController, InvitesController, MemberChangesController],
  providers: [
    FamilyAccessPolicy,
    GetFamilyUseCase,
    CreateFamilyUseCase,
    ListFamilyMembersUseCase,
    SetMemberStatusUseCase,
    ClearMemberStatusUseCase,
    ListMyFamiliesUseCase,
    CreateFamilyInviteUseCase,
    ListFamilyInvitesUseCase,
    RevokeFamilyInviteUseCase,
    ClaimFamilyInviteUseCase,
    PreviewFamilyInviteUseCase,
    LeaveFamilyUseCase,
    DissolveFamilyUseCase,
    RemoveFamilyMemberUseCase,
    SyncMembersUseCase,
    { provide: Clock, useClass: SystemClock },
    { provide: FamilyRepository, useClass: PrismaFamilyRepository },
    { provide: FamilyManagementRepository, useExisting: FamilyRepository },
    { provide: FamilyInviteRepository, useExisting: FamilyRepository },
    { provide: FamilyLifecycleRepository, useExisting: FamilyRepository },
    MembershipRevocationCoordinator,
    {
      provide: MembershipRevocationPort,
      useExisting: MembershipRevocationCoordinator,
    },
    {
      provide: MembershipReactivationPort,
      useExisting: MembershipRevocationCoordinator,
    },
    {
      provide: MemberChangesRepository,
      useClass: PrismaMemberChangesRepository,
    },
    {
      provide: ActiveMembershipReader,
      useClass: PrismaActiveMembershipReader,
    },
  ],
  exports: [
    ActiveMembershipReader,
    FamilyAccessPolicy,
    FamilyLifecycleRepository,
    ListMyFamiliesUseCase,
  ],
})
export class FamilyModule {}
