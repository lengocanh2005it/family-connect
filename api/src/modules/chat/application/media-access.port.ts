/**
 * Port to media storage (F11, #32) for PHOTO messages. Chat never reads media
 * tables itself; the media module will provide the adapter.
 */
export abstract class MediaAccess {
  /**
   * Resolves when `uploaderId` uploaded `mediaId` into `familyId` and it may
   * be attached to a message. Otherwise throws a DomainError: NotFoundError
   * for media the caller cannot see, so outsiders learn nothing.
   */
  abstract assertAttachable(
    mediaId: string,
    uploaderId: string,
    familyId: string
  ): Promise<void>;
}
