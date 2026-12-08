export interface LocationViewer {
  userId: string;
  displayName: string;
}

export interface PrivacyShare {
  id: string;
  familyId: string;
  state: "ACTIVE";
  visibilityMode: "FAMILY" | "RECIPIENTS";
  recipients: string[];
  startedAt: string;
  expiresAt: string;
  viewers: LocationViewer[];
}

export interface PrivacyOverview {
  sessions: PrivacyShare[];
  viewers: LocationViewer[];
  updatedAt: string;
}

export interface DeletionReceipt {
  requestId: string;
  state: "PENDING" | "RESOLVED";
  createdAt: string;
  resolvedAt: string | null;
}

export abstract class PrivacyRepository {
  abstract overview(profileId: string): Promise<PrivacyOverview>;
  abstract stopAll(profileId: string, commandId: string): Promise<void>;
  abstract requestDeletion(
    profileId: string,
    requestId: string
  ): Promise<DeletionReceipt>;
}
