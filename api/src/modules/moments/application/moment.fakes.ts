/** In-memory fakes for Moments unit tests. */
import {
  MediaAlreadyAttachedError,
  MomentRecord,
  MomentRepository,
  NewMoment,
} from "./moment.repository.js";
import { PhotoOwnership } from "./photo-ownership.port.js";

export class InMemoryMoments extends MomentRepository {
  readonly rows: MomentRecord[] = [];
  /** Moves forward one second per insert, so createdAt orders the rows. */
  private tick = Date.parse("2026-12-01T00:00:00Z");

  insertOnce(moment: NewMoment) {
    const existing = this.rows.find(
      (m) => m.authorId === moment.authorId && m.requestId === moment.requestId
    );
    if (existing) return Promise.resolve({ moment: existing, created: false });
    const taken = this.rows.some((m) =>
      m.mediaIds.some((id) => moment.mediaIds.includes(id))
    );
    if (taken) return Promise.reject(new MediaAlreadyAttachedError());
    const at = new Date((this.tick += 1000));
    const row = { ...moment, createdAt: at, updatedAt: at, deletedAt: null };
    this.rows.push(row);
    return Promise.resolve({ moment: row, created: true });
  }

  findByMedia(mediaId: string) {
    const row = this.rows.find((m) => m.mediaIds.includes(mediaId));
    return Promise.resolve(
      row ? { familyId: row.familyId, deleted: row.deletedAt !== null } : null
    );
  }
}

/** Photos keyed by id, each with the uploader and family it was uploaded to. */
export class FakePhotos extends PhotoOwnership {
  private readonly photos = new Map<
    string,
    { uploaderId: string; familyId: string }
  >();

  add(mediaId: string, uploaderId: string, familyId: string) {
    this.photos.set(mediaId, { uploaderId, familyId });
  }

  isOwnedBy(mediaId: string, uploaderId: string, familyId: string) {
    const photo = this.photos.get(mediaId);
    return Promise.resolve(
      photo?.uploaderId === uploaderId && photo.familyId === familyId
    );
  }
}
