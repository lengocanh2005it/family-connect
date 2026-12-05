import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FamilySummary } from "./family.repository.js";

export const familyRoles = ["OWNER", "MEMBER"] as const;
export type FamilyRole = (typeof familyRoles)[number];
export type MyFamily = FamilySummary & { role: FamilyRole };
export type FamilyRosterMember = {
  userId: string;
  displayName: string;
  role: FamilyRole;
};
export type CreateFamilyCommand = {
  profileId: string;
  requestId: string;
  name: string;
};

export abstract class FamilyManagementRepository {
  abstract lockProfile(
    tx: TransactionContext,
    profileId: string
  ): Promise<void>;
  abstract findActiveMembershipFamilyId(
    tx: TransactionContext,
    profileId: string
  ): Promise<string | null>;
  abstract reserveCreation(
    tx: TransactionContext,
    command: CreateFamilyCommand
  ): Promise<boolean>;
  abstract createFamily(
    tx: TransactionContext,
    command: CreateFamilyCommand
  ): Promise<FamilySummary>;
  abstract findAccessibleCreation(
    tx: TransactionContext,
    command: CreateFamilyCommand
  ): Promise<{ family: FamilySummary; originalName: string } | null>;
  abstract listForProfile(profileId: string): Promise<MyFamily[]>;
  abstract findMembersForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilyRosterMember[] | null>;
}
