/** In-memory fakes for Moments unit tests. */
import type { FamilyRepository } from "../../family/application/family.repository.js";
import type { FeedPosition } from "../domain/feed-cursor.js";
import {
  MediaAlreadyAttachedError,
  MomentChanges,
  MomentRecord,
  MomentRepository,
  NewMoment,
} from "./moment.repository.js";
import { PhotoOwnership } from "./photo-ownership.port.js";

export class InMemoryMoments extends MomentRepository {
  readonly rows: MomentRecord[] = [];

  constructor(private readonly families: FamilyRepository) {
    super();
  }

  insertOnce(moment: NewMoment) {
    const existing = this.rows.find(
      (m) => m.authorId === moment.authorId && m.requestId === moment.requestId
    );
    if (existing) return Promise.resolve({ moment: existing, created: false });
    const taken = this.rows.some((m) =>
      m.mediaIds.some((id) => moment.mediaIds.includes(id))
    );
    if (taken) return Promise.reject(new MediaAlreadyAttachedError());
    const row = {
      ...moment,
      updatedAt: moment.createdAt,
      deletedAt: null,
      reactions: [],
    };
    this.rows.push(row);
    return Promise.resolve({ moment: row, created: true });
  }

  findByMedia(mediaId: string) {
    const row = this.rows.find((m) => m.mediaIds.includes(mediaId));
    return Promise.resolve(
      row ? { familyId: row.familyId, deleted: row.deletedAt !== null } : null
    );
  }

  async findForActiveMember(momentId: string, userId: string) {
    const row = this.rows.find((m) => m.id === momentId && !m.deletedAt);
    if (!row) return null;
    const family = await this.families.findForActiveMember(
      row.familyId,
      userId
    );
    return family ? row : null;
  }

  async listFeed(
    familyId: string,
    userId: string,
    before: FeedPosition | null,
    limit: number
  ) {
    if (!(await this.families.findForActiveMember(familyId, userId))) return [];
    const key = (m: { createdAt: Date; id: string }) =>
      `${m.createdAt.toISOString()}|${m.id}`;
    return this.rows
      .filter((m) => m.familyId === familyId && !m.deletedAt)
      .filter((m) => !before || key(m) < key(before))
      .sort((a, b) => (key(a) < key(b) ? 1 : -1))
      .slice(0, limit);
  }

  update(momentId: string, changes: MomentChanges, at: Date) {
    const row = this.rows.find((m) => m.id === momentId && !m.deletedAt);
    if (!row) return Promise.resolve(null);
    const defined = Object.entries(changes).filter(([, v]) => v !== undefined);
    Object.assign(row, Object.fromEntries(defined), { updatedAt: at });
    return Promise.resolve(row);
  }

  softDelete(momentId: string, at: Date) {
    const row = this.rows.find((m) => m.id === momentId && !m.deletedAt);
    if (row) row.deletedAt = at;
    return Promise.resolve(row !== undefined);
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
