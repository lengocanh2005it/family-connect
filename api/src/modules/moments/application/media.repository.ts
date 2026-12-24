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

  /** True when a Moment that is not deleted references this media object. */
  abstract isAttachedToMoment(mediaId: string): Promise<boolean>;

  /** True when `uploaderId` uploaded this media to `familyId`. */
  abstract isOwnedBy(
    mediaId: string,
    uploaderId: string,
    familyId: string
  ): Promise<boolean>;

  /** Returns bounded orphan candidates created strictly before `createdBefore`. */
  abstract findOrphansCreatedBefore(
    createdBefore: Date,
    limit: number
  ): Promise<MediaObjectRecord[]>;

  /**
   * Deletes orphan media and enqueues durable blob cleanup in one transaction.
   * Eligibility is re-checked against the supplied cutoff inside the transaction.
   */
  abstract deleteOrphansCreatedBefore(
    mediaIds: readonly string[],
    createdBefore: Date
  ): Promise<number>;
}
