import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ConflictError } from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import {
  FamilyManagementRepository,
  type CreateFamilyCommand,
} from "./family-management.repository.js";
import {
  AlreadyInFamilyError,
  isActiveFamilyMembershipUniqueError,
} from "./family-membership-conflict.js";

class RequestIdConflictError extends ConflictError {
  override readonly code = "REQUEST_ID_CONFLICT";
}

@Injectable()
export class CreateFamilyUseCase {
  constructor(
    private readonly families: FamilyManagementRepository,
    private readonly transactions: TransactionRunner,
    private readonly access: FamilyAccessPolicy
  ) {}

  async execute(command: CreateFamilyCommand) {
    try {
      return await this.transactions.run(
        async (tx) => {
          await this.families.lockProfile(tx, command.profileId);
          if (await this.families.reserveCreation(tx, command)) {
            if (
              await this.families.findActiveMembershipFamilyId(
                tx,
                command.profileId
              )
            ) {
              throw new AlreadyInFamilyError();
            }
            return {
              family: await this.families.createFamily(tx, command),
              created: true,
            };
          }

          const existing = await this.access.requireAccessible(
            this.families.findAccessibleCreation(tx, command)
          );
          if (existing.originalName !== command.name) {
            throw new RequestIdConflictError(
              "Request ID was used with a different name"
            );
          }
          return { family: existing.family, created: false };
        },
        { isolationLevel: "ReadCommitted" }
      );
    } catch (error) {
      if (isActiveFamilyMembershipUniqueError(error)) {
        throw new AlreadyInFamilyError();
      }
      throw error;
    }
  }
}

@Injectable()
export class ListMyFamiliesUseCase {
  constructor(private readonly families: FamilyManagementRepository) {}

  execute(profileId: string) {
    return this.families.listForProfile(profileId);
  }
}

@Injectable()
export class ListFamilyMembersUseCase {
  constructor(
    private readonly families: FamilyManagementRepository,
    private readonly access: FamilyAccessPolicy,
    private readonly clock: Clock
  ) {}

  execute(profileId: string, familyId: string) {
    return this.access.requireAccessible(
      this.families.findMembersForActiveMember(
        familyId,
        profileId,
        this.clock.now()
      )
    );
  }
}
