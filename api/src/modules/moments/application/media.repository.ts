import type { MediaObjectRecord } from "../domain/media-object.js";

export interface CreateMediaObjectInput {
  id: string;
  familyId: string;
  uploaderId: string;
  storagePath: string;
  mimeType: string;
  sizeBytes: number;
}

export abstract class MediaRepository {
  abstract create(input: CreateMediaObjectInput): Promise<MediaObjectRecord>;

  /**
   * Finds a media object only if `callerId` has an ACTIVE membership in the
   * owning family. Returns null when the media does not exist or caller is an outsider.
   */
  abstract findForActiveMember(
    mediaId: string,
    callerId: string
  ): Promise<MediaObjectRecord | null>;
}
