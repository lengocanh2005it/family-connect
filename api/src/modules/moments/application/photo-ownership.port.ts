/**
 * What Moments asks the media module about a photo (adapter in
 * infrastructure/media-module-photos.ts), so use cases never touch media code.
 */
export abstract class PhotoOwnership {
  /**
   * True when `uploaderId` uploaded `mediaId` into `familyId` and is still an
   * active member there. An unknown id or someone else's photo is false.
   */
  abstract isOwnedBy(
    mediaId: string,
    uploaderId: string,
    familyId: string
  ): Promise<boolean>;
}
