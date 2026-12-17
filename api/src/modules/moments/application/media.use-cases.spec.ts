import { Readable } from "node:stream";
import {
  NotFoundError,
  PayloadTooLargeError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import type {
  FamilyRepository,
  FamilySummary,
} from "../../family/application/family.repository.js";
import { MAX_MEDIA_SIZE_BYTES } from "../domain/media-format.js";
import type { MediaObjectRecord } from "../domain/media-object.js";
import {
  ImageSanitizerPort,
  type SanitizedImage,
} from "./image-sanitizer.port.js";
import { MediaStoragePort } from "./media-storage.port.js";
import {
  type CreateMediaObjectInput,
  MediaRepository,
} from "./media.repository.js";
import { GetMediaStreamUseCase } from "./get-media-stream.use-case.js";
import { UploadMediaUseCase } from "./upload-media.use-case.js";
import {
  AttachmentAccessChecker,
  AttachmentAccessRegistry,
  type AttachmentDecision,
} from "./attachment-access.js";

const FAMILY_ID = "11111111-1111-4111-8111-111111111111";
const MEMBER_ID = "22222222-2222-4222-8222-222222222222";
const OUTSIDER_ID = "33333333-3333-4333-8333-333333333333";
const MEDIA_ID = "44444444-4444-4444-8444-444444444444";

const VALID_JPEG_HEADER = Buffer.from([
  0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46,
]);

class FakeFamilyRepository {
  private readonly members = new Set<string>([`${FAMILY_ID}:${MEMBER_ID}`]);

  async findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null> {
    if (!this.members.has(`${familyId}:${profileId}`)) return null;
    return { id: familyId, name: "Test Family" };
  }
}

class FakeMediaRepository extends MediaRepository {
  readonly records = new Map<string, MediaObjectRecord>();
  readonly activeMembers = new Set<string>([`${FAMILY_ID}:${MEMBER_ID}`]);
  failOnCreate = false;

  async create(input: CreateMediaObjectInput): Promise<MediaObjectRecord> {
    if (this.failOnCreate) {
      throw new Error("DB write failed");
    }
    const record: MediaObjectRecord = {
      ...input,
      createdAt: new Date("2026-12-02T12:00:00.000Z"),
    };
    this.records.set(record.id, record);
    return record;
  }

  async findForActiveMember(
    mediaId: string,
    callerId: string
  ): Promise<MediaObjectRecord | null> {
    const record = this.records.get(mediaId);
    if (!record) return null;
    if (!this.activeMembers.has(`${record.familyId}:${callerId}`)) return null;
    return record;
  }

  readonly momentMediaIds = new Set<string>();

  async isAttachedToMoment(mediaId: string) {
    return this.momentMediaIds.has(mediaId);
  }

  async isOwnedBy(mediaId: string, uploaderId: string, familyId: string) {
    const record = this.records.get(mediaId);
    return record?.uploaderId === uploaderId && record.familyId === familyId;
  }

  async findOrphansCreatedBefore(createdBefore: Date, limit: number) {
    return [...this.records.values()]
      .filter((record) => record.createdAt.getTime() < createdBefore.getTime())
      .slice(0, limit);
  }

  async deleteOrphansCreatedBefore(
    mediaIds: readonly string[],
    createdBefore: Date
  ) {
    let deleted = 0;
    for (const mediaId of mediaIds) {
      const record = this.records.get(mediaId);
      if (!record || record.createdAt.getTime() >= createdBefore.getTime()) {
        continue;
      }
      this.records.delete(mediaId);
      deleted += 1;
    }
    return deleted;
  }
}

class FakeImageSanitizer extends ImageSanitizerPort {
  calls = 0;

  async sanitize(
    _buffer: Buffer,
    format: "image/jpeg" | "image/png" | "image/webp"
  ): Promise<SanitizedImage> {
    this.calls += 1;
    const cleanBuffer = Buffer.from("sanitized-image-bytes");
    return {
      buffer: cleanBuffer,
      mimeType: format,
      sizeBytes: cleanBuffer.length,
      width: 800,
      height: 600,
    };
  }
}

class FakeMediaStorage extends MediaStoragePort {
  readonly files = new Map<string, Buffer>();
  deletedPaths: string[] = [];

  async save(buffer: Buffer, extension: string): Promise<string> {
    const storagePath = `random-uuid-1234.${extension}`;
    this.files.set(storagePath, buffer);
    return storagePath;
  }

  async openReadStream(storagePath: string): Promise<Readable> {
    const data = this.files.get(storagePath);
    if (!data) throw new Error("File not found");
    return Readable.from(data);
  }

  async delete(storagePath: string): Promise<void> {
    this.deletedPaths.push(storagePath);
    this.files.delete(storagePath);
  }
}

class FixedIdGenerator extends IdGenerator {
  next(): string {
    return MEDIA_ID;
  }
}

describe("Media use cases", () => {
  let familyPolicy: FamilyAccessPolicy;
  let mediaRepo: FakeMediaRepository;
  let sanitizer: FakeImageSanitizer;
  let storage: FakeMediaStorage;
  let uploadMedia: UploadMediaUseCase;
  let getMediaStream: GetMediaStreamUseCase;

  beforeEach(() => {
    familyPolicy = new FamilyAccessPolicy(
      new FakeFamilyRepository() as unknown as FamilyRepository
    );
    mediaRepo = new FakeMediaRepository();
    sanitizer = new FakeImageSanitizer();
    storage = new FakeMediaStorage();
    uploadMedia = new UploadMediaUseCase(
      familyPolicy,
      sanitizer,
      storage,
      mediaRepo,
      new FixedIdGenerator()
    );
    getMediaStream = new GetMediaStreamUseCase(
      familyPolicy,
      mediaRepo,
      storage,
      new AttachmentAccessRegistry()
    );
  });

  describe("UploadMediaUseCase", () => {
    it("returns 404 NotFoundError for an outsider without touching sanitizer or storage", async () => {
      await expect(
        uploadMedia.execute({
          callerId: OUTSIDER_ID,
          familyId: FAMILY_ID,
          buffer: VALID_JPEG_HEADER,
        })
      ).rejects.toThrow(NotFoundError);

      expect(sanitizer.calls).toBe(0);
      expect(storage.files.size).toBe(0);
      expect(mediaRepo.records.size).toBe(0);
    });

    it("rejects files larger than 10 MB with PayloadTooLargeError", async () => {
      const oversized = Buffer.alloc(MAX_MEDIA_SIZE_BYTES + 1);
      VALID_JPEG_HEADER.copy(oversized);

      await expect(
        uploadMedia.execute({
          callerId: MEMBER_ID,
          familyId: FAMILY_ID,
          buffer: oversized,
        })
      ).rejects.toThrow(PayloadTooLargeError);
    });

    it("rejects empty files with ValidationError", async () => {
      await expect(
        uploadMedia.execute({
          callerId: MEMBER_ID,
          familyId: FAMILY_ID,
          buffer: Buffer.alloc(0),
        })
      ).rejects.toThrow(ValidationError);
    });

    it("rejects spoofed MIME files (e.g. text masquerading as .jpg) with ValidationError", async () => {
      const textFile = Buffer.from("<?php echo 'hack'; ?>");

      await expect(
        uploadMedia.execute({
          callerId: MEMBER_ID,
          familyId: FAMILY_ID,
          buffer: textFile,
        })
      ).rejects.toThrow(ValidationError);
    });

    it("sanitizes, stores with random filename, and persists metadata for active member", async () => {
      const result = await uploadMedia.execute({
        callerId: MEMBER_ID,
        familyId: FAMILY_ID,
        buffer: VALID_JPEG_HEADER,
      });

      expect(result).toEqual({
        id: MEDIA_ID,
        familyId: FAMILY_ID,
        uploaderId: MEMBER_ID,
        mimeType: "image/jpeg",
        sizeBytes: Buffer.from("sanitized-image-bytes").length,
        width: 800,
        height: 600,
        createdAt: new Date("2026-12-02T12:00:00.000Z"),
      });

      const stored = mediaRepo.records.get(MEDIA_ID);
      expect(stored).toBeDefined();
      expect(stored?.storagePath).toBe("random-uuid-1234.jpg");
      expect(storage.files.has("random-uuid-1234.jpg")).toBe(true);
    });

    it("deletes stored file if DB persistence fails", async () => {
      mediaRepo.failOnCreate = true;

      await expect(
        uploadMedia.execute({
          callerId: MEMBER_ID,
          familyId: FAMILY_ID,
          buffer: VALID_JPEG_HEADER,
        })
      ).rejects.toThrow("DB write failed");

      expect(storage.deletedPaths).toEqual(["random-uuid-1234.jpg"]);
      expect(storage.files.size).toBe(0);
    });
  });

  describe("GetMediaStreamUseCase", () => {
    it("returns 404 NotFoundError when media does not exist or caller is an outsider", async () => {
      await uploadMedia.execute({
        callerId: MEMBER_ID,
        familyId: FAMILY_ID,
        buffer: VALID_JPEG_HEADER,
      });

      await expect(
        getMediaStream.execute({
          callerId: OUTSIDER_ID,
          mediaId: MEDIA_ID,
        })
      ).rejects.toThrow(NotFoundError);

      await expect(
        getMediaStream.execute({
          callerId: MEMBER_ID,
          mediaId: "99999999-9999-4999-8999-999999999999",
        })
      ).rejects.toThrow(NotFoundError);
    });

    it("streams media with MIME type and size for an active family member", async () => {
      await uploadMedia.execute({
        callerId: MEMBER_ID,
        familyId: FAMILY_ID,
        buffer: VALID_JPEG_HEADER,
      });

      const result = await getMediaStream.execute({
        callerId: MEMBER_ID,
        mediaId: MEDIA_ID,
      });

      expect(result.mimeType).toBe("image/jpeg");
      expect(result.sizeBytes).toBe(
        Buffer.from("sanitized-image-bytes").length
      );

      const chunks: Buffer[] = [];
      for await (const chunk of result.stream) {
        chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
      }
      expect(Buffer.concat(chunks).toString("utf8")).toBe(
        "sanitized-image-bytes"
      );
    });

    class FakeChecker extends AttachmentAccessChecker {
      decisions = new Map<string, AttachmentDecision>();

      check(_callerId: string, mediaId: string) {
        return Promise.resolve(this.decisions.get(mediaId) ?? "NOT_ATTACHED");
      }
    }

    async function uploadedBy(uploaderId = MEMBER_ID) {
      mediaRepo.activeMembers.add(`${FAMILY_ID}:${uploaderId}`);
      await uploadMedia.execute({
        callerId: uploaderId,
        familyId: FAMILY_ID,
        buffer: VALID_JPEG_HEADER,
      });
    }

    it("lets a conversation reader download a chat photo, and hides it from another family member", async () => {
      const OTHER_MEMBER = "55555555-5555-4555-8555-555555555555";
      mediaRepo.activeMembers.add(`${FAMILY_ID}:${OTHER_MEMBER}`);
      const checker = new FakeChecker();
      checker.decisions.set(MEDIA_ID, "DENIED");
      const stream = new GetMediaStreamUseCase(
        familyPolicy,
        mediaRepo,
        storage,
        registryWith(checker)
      );
      await uploadedBy();

      await expect(
        stream.execute({ callerId: MEMBER_ID, mediaId: MEDIA_ID })
      ).rejects.toThrow(NotFoundError);

      checker.decisions.set(MEDIA_ID, "ALLOWED");
      await expect(
        stream.execute({ callerId: OTHER_MEMBER, mediaId: MEDIA_ID })
      ).resolves.toBeDefined();
    });

    it("keeps Moment media readable by every active family member", async () => {
      const OTHER_MEMBER = "55555555-5555-4555-8555-555555555555";
      mediaRepo.activeMembers.add(`${FAMILY_ID}:${OTHER_MEMBER}`);
      const checker = new FakeChecker();
      checker.decisions.set(MEDIA_ID, "DENIED");
      const stream = new GetMediaStreamUseCase(
        familyPolicy,
        mediaRepo,
        storage,
        registryWith(checker)
      );
      await uploadedBy();
      mediaRepo.momentMediaIds.add(MEDIA_ID);

      await expect(
        stream.execute({
          callerId: OTHER_MEMBER,
          mediaId: MEDIA_ID,
        })
      ).resolves.toBeDefined();
    });

    it("serves unattached media to its uploader only", async () => {
      const OTHER_MEMBER = "55555555-5555-4555-8555-555555555555";
      mediaRepo.activeMembers.add(`${FAMILY_ID}:${OTHER_MEMBER}`);
      await uploadedBy();

      await expect(
        getMediaStream.execute({ callerId: OTHER_MEMBER, mediaId: MEDIA_ID })
      ).rejects.toThrow(NotFoundError);
      await expect(
        getMediaStream.execute({ callerId: MEMBER_ID, mediaId: MEDIA_ID })
      ).resolves.toBeDefined();
    });

    function registryWith(checker: AttachmentAccessChecker) {
      const registry = new AttachmentAccessRegistry();
      registry.register(checker);
      return registry;
    }
  });
});
