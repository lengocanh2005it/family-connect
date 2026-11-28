import { Injectable } from "@nestjs/common";
import { ConflictError, NotFoundError } from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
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
    private readonly transactions: TransactionRunner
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

        const existing = await this.families.findAccessibleCreation(
          tx,
          command
        );
        if (!existing) throw new NotFoundError("Not found");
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
  constructor(private readonly families: FamilyManagementRepository) {}

  async execute(profileId: string, familyId: string) {
    const members = await this.families.findMembersForActiveMember(
      familyId,
      profileId
    );
    if (members.length === 0) throw new NotFoundError("Not found");
    return members;
  }
}
