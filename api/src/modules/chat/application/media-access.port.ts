/**
 * What chat needs from media. Implemented in infrastructure by an adapter over
 * the media module's application port, so chat never imports its internals.
 */
export abstract class MediaAccess {
  /** True when the media was uploaded by `uploaderId` to `familyId`. */
  abstract isOwnedBy(
    mediaId: string,
    uploaderId: string,
    familyId: string
  ): Promise<boolean>;
}
