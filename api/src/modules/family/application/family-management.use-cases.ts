import { Injectable } from "@nestjs/common";
import { ConflictError } from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import {
  FamilyManagementRepository,
  type CreateFamilyCommand,
} from "./family-management.repository.js";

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

  execute(command: CreateFamilyCommand) {
    return this.transactions.run(
      async (tx) => {
        if (await this.families.reserveCreation(tx, command)) {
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
    private readonly access: FamilyAccessPolicy
  ) {}

  execute(profileId: string, familyId: string) {
    return this.access.requireAccessible(
      this.families.findMembersForActiveMember(familyId, profileId)
    );
  }
}
