export {
  COMMENT_BODY_MAX_LENGTH,
  DEFAULT_PAGE_LIMIT,
  MAX_PAGE_LIMIT,
  MOMENT_CAPTION_MAX_LENGTH,
  MOMENT_MEDIA_MAX_COUNT,
  MOMENT_PLACE_NAME_MAX_LENGTH,
} from "../domain/moment-rules.js";
import type { ReactionCounts, ReactionType } from "../domain/reaction.js";

export interface MomentAuthor {
  id: string;
  displayName: string;
  avatarPath: string | null;
}

export interface MomentMediaItem {
  id: string;
  mimeType: string;
  sizeBytes: number;
  sortOrder: number;
}

export interface MomentRecord {
  id: string;
  familyId: string;
  authorId: string;
  requestId: string;
  author: MomentAuthor;
  caption: string | null;
  placeName: string | null;
  lat: number | null;
  lon: number | null;
  momentAt: Date;
  createdAt: Date;
  updatedAt: Date;
  deletedAt: Date | null;
  media: MomentMediaItem[];
  commentCount: number;
  reactionCounts: ReactionCounts;
  /** The reaction of the member the record was read for, null when none. */
  myReaction: ReactionType | null;
}

export interface MomentPage {
  items: MomentRecord[];
  nextCursor: string | null;
}

export interface MediaObjectOwnership {
  id: string;
  familyId: string;
  uploaderId: string;
  mimeType: string;
  sizeBytes: number;
}

export interface CreateMomentData {
  id: string;
  familyId: string;
  authorId: string;
  requestId: string;
  caption: string | null;
  placeName: string | null;
  lat: number | null;
  lon: number | null;
  momentAt: Date;
  now: Date;
  mediaIds: readonly string[];
}

export interface UpdateMomentData {
  caption?: string | null;
  placeName?: string | null;
  lat?: number | null;
  lon?: number | null;
  momentAt?: Date;
  updatedAt: Date;
}

export interface CursorPaginationOptions {
  cursor?: { createdAt: Date; id: string };
  limit: number;
}

export abstract class MomentRepository {
  abstract findByAuthorAndRequestId(
    authorId: string,
    requestId: string
  ): Promise<MomentRecord | null>;

  abstract findMediaObjectsByIds(
    mediaIds: readonly string[]
  ): Promise<MediaObjectOwnership[]>;

  abstract create(data: CreateMomentData): Promise<MomentRecord>;

  abstract findByIdForActiveMember(
    momentId: string,
    callerId: string
  ): Promise<MomentRecord | null>;

  abstract update(
    momentId: string,
    data: UpdateMomentData
  ): Promise<MomentRecord>;

  abstract softDelete(momentId: string, deletedAt: Date): Promise<void>;

  /** viewerId: whose own reaction fills MomentRecord.myReaction. */
  abstract listByFamily(
    familyId: string,
    options: CursorPaginationOptions,
    viewerId: string
  ): Promise<MomentPage>;
}

export interface CommentRecord {
  id: string;
  momentId: string;
  authorId: string;
  author: MomentAuthor;
  body: string;
  createdAt: Date;
  updatedAt: Date;
  deletedAt: Date | null;
}

export interface CommentWithFamily extends CommentRecord {
  familyId: string;
}

export interface CommentPage {
  items: CommentRecord[];
  nextCursor: string | null;
}

export interface CreateCommentData {
  id: string;
  momentId: string;
  authorId: string;
  clientCommentId: string | null;
  body: string;
  now: Date;
}

/** `created` is false when the author's key already stored a comment. */
export interface StoredComment {
  comment: CommentRecord;
  created: boolean;
}

export abstract class MomentCommentRepository {
  /**
   * Stores the comment unless (authorId, clientCommentId) already exists, and
   * returns the stored one either way. Concurrent duplicates store one row,
   * and only the call that stored it gets `created: true`.
   */
  abstract create(data: CreateCommentData): Promise<StoredComment>;

  abstract findByIdForActiveMember(
    commentId: string,
    callerId: string
  ): Promise<CommentWithFamily | null>;

  abstract update(
    commentId: string,
    body: string,
    updatedAt: Date
  ): Promise<CommentRecord>;

  abstract softDelete(commentId: string, deletedAt: Date): Promise<void>;

  abstract listByMoment(
    momentId: string,
    options: CursorPaginationOptions
  ): Promise<CommentPage>;
}
