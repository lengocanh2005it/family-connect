export type FamilySummary = { id: string; name: string };

export abstract class FamilyRepository {
  abstract findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null>;
}
