import { Clock } from "../../../shared/clock.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import type { FamilyRepository } from "../../family/application/family.repository.js";
import { encodeCursor } from "../domain/moment-rules.js";
import {
  type ReactionSummary,
  type ReactionType,
  emptyReactionCounts,
  summarizeReactions,
} from "../domain/reaction.js";
import type { MediaObjectRecord } from "../domain/media-object.js";
import {
  type CreateMediaObjectInput,
  MediaRepository,
} from "./media.repository.js";
import {
  MomentReactionRepository,
  type SetReactionData,
} from "./moment-reaction.repository.js";
import {
  type CommentPage,
  type CommentRecord,
  type CommentWithFamily,
  type CreateCommentData,
  type CreateMomentData,
  type CursorPaginationOptions,
  type MediaObjectOwnership,
  MomentCommentRepository,
  type MomentPage,
  type MomentRecord,
  MomentRepository,
  type StoredComment,
  type UpdateMomentData,
} from "./moment.repository.js";

export class FakeClock extends Clock {
  private current: Date;

  constructor(initial = new Date("2026-12-02T10:00:00.000Z")) {
    super();
    this.current = new Date(initial);
  }

  now(): Date {
    return new Date(this.current);
  }

  advanceMs(ms: number): void {
    this.current = new Date(this.current.getTime() + ms);
  }

  set(date: Date): void {
    this.current = new Date(date);
  }
}

export class FakeIdGenerator extends IdGenerator {
  private counter = 0;

  next(): string {
    this.counter += 1;
    const hex = this.counter.toString(16).padStart(12, "0");
    return `00000000-0000-4000-8000-${hex}`;
  }
}

export class FakeMomentStore {
  readonly memberships = new Set<string>();
  readonly families = new Map<string, string>();
  readonly media = new Map<string, MediaObjectOwnership>();
  readonly moments = new Map<string, MomentRecord>();
  readonly comments = new Map<string, CommentRecord>();
  /** Comment id to the author's clientCommentId (#333). */
  readonly commentKeys = new Map<string, string>();
  /** Key `${momentId}:${userId}`: one reaction per member per moment. */
  readonly reactions = new Map<string, ReactionType>();

  reactionSummary(momentId: string, viewerId: string): ReactionSummary {
    const rows: { userId: string; type: ReactionType }[] = [];
    for (const [key, type] of this.reactions) {
      const [id, userId] = key.split(":");
      if (id === momentId && userId) rows.push({ userId, type });
    }
    return summarizeReactions(rows, viewerId);
  }

  addMember(familyId: string, userId: string, familyName = "Family"): void {
    this.families.set(familyId, familyName);
    this.memberships.add(`${familyId}:${userId}`);
  }

  removeMember(familyId: string, userId: string): void {
    this.memberships.delete(`${familyId}:${userId}`);
  }

  isActiveMember(familyId: string, userId: string): boolean {
    return this.memberships.has(`${familyId}:${userId}`);
  }

  addMedia(item: MediaObjectOwnership): void {
    this.media.set(item.id, item);
  }
}

export function createFakeAccessPolicy(
  store: FakeMomentStore
): FamilyAccessPolicy {
  const familyRepo: FamilyRepository = {
    async findForActiveMember(familyId, profileId) {
      if (!store.isActiveMember(familyId, profileId)) return null;
      return {
        id: familyId,
        name: store.families.get(familyId) ?? "Family",
      };
    },
    async lockFamily(_tx, familyId) {
      return store.families.has(familyId);
    },
    async lockProfile() {},
    async findActiveMembershipRole(_tx, familyId, profileId) {
      return store.isActiveMember(familyId, profileId) ? "MEMBER" : null;
    },
  };
  return new FamilyAccessPolicy(familyRepo);
}

export class FakeMomentRepository extends MomentRepository {
  constructor(private readonly store: FakeMomentStore) {
    super();
  }

  private countActiveComments(momentId: string): number {
    let count = 0;
    for (const c of this.store.comments.values()) {
      if (c.momentId === momentId && c.deletedAt === null) count += 1;
    }
    return count;
  }

  private hydrate(record: MomentRecord, viewerId: string): MomentRecord {
    const reactions = this.store.reactionSummary(record.id, viewerId);
    return {
      ...record,
      media: [...record.media],
      commentCount: this.countActiveComments(record.id),
      reactionCounts: reactions.counts,
      myReaction: reactions.mine,
    };
  }

  async findByAuthorAndRequestId(
    authorId: string,
    requestId: string
  ): Promise<MomentRecord | null> {
    for (const m of this.store.moments.values()) {
      if (m.authorId === authorId && m.requestId === requestId) {
        return this.hydrate(m, authorId);
      }
    }
    return null;
  }

  async findMediaObjectsByIds(
    mediaIds: readonly string[]
  ): Promise<MediaObjectOwnership[]> {
    const found: MediaObjectOwnership[] = [];
    for (const id of mediaIds) {
      const m = this.store.media.get(id);
      if (m) found.push(m);
    }
    return found;
  }

  async create(data: CreateMomentData): Promise<MomentRecord> {
    for (const existing of this.store.moments.values()) {
      if (
        existing.authorId === data.authorId &&
        existing.requestId === data.requestId
      ) {
        throw new Error("REQUEST_ID_CONFLICT");
      }
    }
    const media = data.mediaIds.map((mediaId, index) => {
      const m = this.store.media.get(mediaId);
      if (!m) throw new Error(`Missing media ${mediaId}`);
      return {
        id: m.id,
        mimeType: m.mimeType,
        sizeBytes: m.sizeBytes,
        sortOrder: index,
      };
    });
    const record: MomentRecord = {
      id: data.id,
      familyId: data.familyId,
      authorId: data.authorId,
      requestId: data.requestId,
      author: {
        id: data.authorId,
        displayName: `User ${data.authorId}`,
        avatarPath: null,
      },
      caption: data.caption,
      placeName: data.placeName,
      lat: data.lat,
      lon: data.lon,
      momentAt: data.momentAt,
      createdAt: data.now,
      updatedAt: data.now,
      deletedAt: null,
      media,
      commentCount: 0,
      reactionCounts: emptyReactionCounts(),
      myReaction: null,
    };
    this.store.moments.set(record.id, record);
    return this.hydrate(record, data.authorId);
  }

  async findByIdForActiveMember(
    momentId: string,
    callerId: string
  ): Promise<MomentRecord | null> {
    const moment = this.store.moments.get(momentId);
    if (!moment || moment.deletedAt !== null) return null;
    if (!this.store.isActiveMember(moment.familyId, callerId)) return null;
    return this.hydrate(moment, callerId);
  }

  async update(
    momentId: string,
    data: UpdateMomentData
  ): Promise<MomentRecord> {
    const existing = this.store.moments.get(momentId);
    if (!existing) throw new Error("Moment not found");
    const updated: MomentRecord = {
      ...existing,
      caption: data.caption !== undefined ? data.caption : existing.caption,
      placeName:
        data.placeName !== undefined ? data.placeName : existing.placeName,
      lat: data.lat !== undefined ? data.lat : existing.lat,
      lon: data.lon !== undefined ? data.lon : existing.lon,
      momentAt: data.momentAt !== undefined ? data.momentAt : existing.momentAt,
      updatedAt: data.updatedAt,
    };
    this.store.moments.set(momentId, updated);
    return this.hydrate(updated, updated.authorId);
  }

  async softDelete(momentId: string, deletedAt: Date): Promise<void> {
    const existing = this.store.moments.get(momentId);
    if (!existing) return;
    this.store.moments.set(momentId, { ...existing, deletedAt });
  }

  async listByFamily(
    familyId: string,
    options: CursorPaginationOptions,
    viewerId: string
  ): Promise<MomentPage> {
    const all = [...this.store.moments.values()]
      .filter((m) => m.familyId === familyId && m.deletedAt === null)
      .sort((a, b) => {
        const timeDiff = b.createdAt.getTime() - a.createdAt.getTime();
        if (timeDiff !== 0) return timeDiff;
        return b.id.localeCompare(a.id);
      });

    const filtered = options.cursor
      ? all.filter((m) => {
          const t = m.createdAt.getTime();
          const ct = options.cursor!.createdAt.getTime();
          if (t < ct) return true;
          if (t > ct) return false;
          return m.id.localeCompare(options.cursor!.id) < 0;
        })
      : all;

    const slice = filtered.slice(0, options.limit);
    const hasMore = filtered.length > options.limit;
    const last = slice[slice.length - 1];
    return {
      items: slice.map((m) => this.hydrate(m, viewerId)),
      nextCursor:
        hasMore && last ? encodeCursor(last.createdAt, last.id) : null,
    };
  }
}

export class FakeMomentCommentRepository extends MomentCommentRepository {
  constructor(private readonly store: FakeMomentStore) {
    super();
  }

  async create(data: CreateCommentData): Promise<StoredComment> {
    const existing =
      data.clientCommentId === null
        ? undefined
        : [...this.store.comments.values()].find(
            (c) =>
              c.authorId === data.authorId &&
              this.store.commentKeys.get(c.id) === data.clientCommentId
          );
    if (existing) return { comment: { ...existing }, created: false };
    const record: CommentRecord = {
      id: data.id,
      momentId: data.momentId,
      authorId: data.authorId,
      author: {
        id: data.authorId,
        displayName: `User ${data.authorId}`,
        avatarPath: null,
      },
      body: data.body,
      createdAt: data.now,
      updatedAt: data.now,
      deletedAt: null,
    };
    this.store.comments.set(record.id, record);
    if (data.clientCommentId !== null) {
      this.store.commentKeys.set(record.id, data.clientCommentId);
    }
    return { comment: { ...record }, created: true };
  }

  async findByIdForActiveMember(
    commentId: string,
    callerId: string
  ): Promise<CommentWithFamily | null> {
    const comment = this.store.comments.get(commentId);
    if (!comment || comment.deletedAt !== null) return null;
    const moment = this.store.moments.get(comment.momentId);
    if (!moment || moment.deletedAt !== null) return null;
    if (!this.store.isActiveMember(moment.familyId, callerId)) return null;
    return { ...comment, familyId: moment.familyId };
  }

  async update(
    commentId: string,
    body: string,
    updatedAt: Date
  ): Promise<CommentRecord> {
    const existing = this.store.comments.get(commentId);
    if (!existing) throw new Error("Comment not found");
    const updated: CommentRecord = { ...existing, body, updatedAt };
    this.store.comments.set(commentId, updated);
    return { ...updated };
  }

  async softDelete(commentId: string, deletedAt: Date): Promise<void> {
    const existing = this.store.comments.get(commentId);
    if (!existing) return;
    this.store.comments.set(commentId, { ...existing, deletedAt });
  }

  async listByMoment(
    momentId: string,
    options: CursorPaginationOptions
  ): Promise<CommentPage> {
    const all = [...this.store.comments.values()]
      .filter((c) => c.momentId === momentId && c.deletedAt === null)
      .sort((a, b) => {
        const timeDiff = a.createdAt.getTime() - b.createdAt.getTime();
        if (timeDiff !== 0) return timeDiff;
        return a.id.localeCompare(b.id);
      });

    const filtered = options.cursor
      ? all.filter((c) => {
          const t = c.createdAt.getTime();
          const ct = options.cursor!.createdAt.getTime();
          if (t > ct) return true;
          if (t < ct) return false;
          return c.id.localeCompare(options.cursor!.id) > 0;
        })
      : all;

    const slice = filtered.slice(0, options.limit);
    const hasMore = filtered.length > options.limit;
    const last = slice[slice.length - 1];
    return {
      items: slice.map((c) => ({ ...c })),
      nextCursor:
        hasMore && last ? encodeCursor(last.createdAt, last.id) : null,
    };
  }
}

export interface FakeCleanupTask {
  dedupKey: string;
  kind: "MEDIA_DELETE";
  familyId: string;
  storagePath: string;
}

export class FakeMediaRepository extends MediaRepository {
  readonly records = new Map<string, MediaObjectRecord>();
  readonly attachedMediaIds = new Set<string>();
  readonly chatMediaIds = new Set<string>();
  readonly cleanupTasks: FakeCleanupTask[] = [];

  async create(input: CreateMediaObjectInput): Promise<MediaObjectRecord> {
    const record: MediaObjectRecord = {
      id: input.id,
      familyId: input.familyId,
      uploaderId: input.uploaderId,
      storagePath: input.storagePath,
      mimeType: input.mimeType,
      sizeBytes: input.sizeBytes,
      createdAt: new Date(),
    };
    this.records.set(record.id, record);
    return record;
  }

  async findForActiveMember(mediaId: string, callerId: string) {
    const record = this.records.get(mediaId);
    if (!record) return null;
    // Membership is covered by dedicated media tests; this fake is for cleanup.
    void callerId;
    return record;
  }

  async isAttachedToMoment(mediaId: string) {
    return this.attachedMediaIds.has(mediaId);
  }

  async isOwnedBy(mediaId: string, uploaderId: string, familyId: string) {
    const record = this.records.get(mediaId);
    return record?.uploaderId === uploaderId && record.familyId === familyId;
  }

  async findOrphansCreatedBefore(createdBefore: Date, limit: number) {
    return [...this.records.values()]
      .filter((record) => this.isOrphan(record, createdBefore))
      .sort((a, b) => a.createdAt.getTime() - b.createdAt.getTime())
      .slice(0, limit);
  }

  async deleteOrphansCreatedBefore(
    mediaIds: readonly string[],
    createdBefore: Date
  ) {
    let deleted = 0;
    for (const mediaId of mediaIds) {
      const record = this.records.get(mediaId);
      if (!record || !this.isOrphan(record, createdBefore)) continue;
      this.records.delete(mediaId);
      const dedupKey = `media:orphan:${mediaId}`;
      if (!this.cleanupTasks.some((task) => task.dedupKey === dedupKey)) {
        this.cleanupTasks.push({
          dedupKey,
          kind: "MEDIA_DELETE",
          familyId: record.familyId,
          storagePath: record.storagePath,
        });
      }
      deleted += 1;
    }
    return deleted;
  }

  private isOrphan(record: MediaObjectRecord, createdBefore: Date): boolean {
    return (
      record.createdAt.getTime() < createdBefore.getTime() &&
      !this.attachedMediaIds.has(record.id) &&
      !this.chatMediaIds.has(record.id)
    );
  }
}

export class FakeMomentReactionRepository extends MomentReactionRepository {
  constructor(private readonly store: FakeMomentStore) {
    super();
  }

  async set(data: SetReactionData): Promise<void> {
    this.store.reactions.set(`${data.momentId}:${data.userId}`, data.type);
  }

  async remove(momentId: string, userId: string): Promise<void> {
    this.store.reactions.delete(`${momentId}:${userId}`);
  }

  async summary(momentId: string, viewerId: string): Promise<ReactionSummary> {
    return this.store.reactionSummary(momentId, viewerId);
  }
}
