export abstract class AvatarRepository {
  /**
   * Stores the path of the caller's new picture (null removes it) and queues
   * the old file for deletion, in one transaction. False when the Profile no
   * longer exists.
   */
  abstract replace(
    profileId: string,
    storagePath: string | null
  ): Promise<boolean>;

  /**
   * The picture of `profileId` as `callerId` may see it: their own, or that of
   * a Profile who is an active member of the same Family right now. Null for
   * everyone else, for an unknown Profile and when there is no picture.
   */
  abstract findPathVisibleTo(
    profileId: string,
    callerId: string
  ): Promise<string | null>;
}
