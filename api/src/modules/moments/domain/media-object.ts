export interface MediaObjectRecord {
  id: string;
  familyId: string;
  uploaderId: string;
  storagePath: string;
  mimeType: string;
  sizeBytes: number;
  createdAt: Date;
}
