import { jest } from "@jest/globals";
import { Readable } from "node:stream";
import {
  NotFoundError,
  PayloadTooLargeError,
  UnsupportedMediaTypeError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  FakeFamilyRepository,
  FakeIdGenerator,
} from "../../location/application/fakes.js";
import { MAX_MEDIA_BYTES, type ImageMimeType } from "../domain/image-type.js";
import {
  AttachmentAccess,
  AttachmentAccessRegistry,
  type AttachmentVerdict,
} from "./attachment-access.js";
import { GetMediaUseCase } from "./get-media.use-case.js";
import {
  CleanImage,
  FileStorage,
  ImageSanitizer,
  MediaRecord,
  MediaRepository,
  NewMedia,
} from "./media.ports.js";
import { UploadMediaUseCase } from "./upload-media.use-case.js";

const FAMILY = "family-1";
const OTHER_FAMILY = "family-2";
const ALICE = "alice";
const BOB = "bob";
const OUTSIDER = "mallory";

const JPEG = Uint8Array.from([0xff, 0xd8, 0xff, 0xe1, 1, 2, 3]);
const CLEAN = Uint8Array.from([0xff, 0xd8, 0xff, 0xdb, 9]);

class InMemoryMedia extends MediaRepository {
  readonly rows: MediaRecord[] = [];
  failNextCreate = false;

  constructor(private readonly families: FakeFamilyRepository) {
    super();
  }

  create(media: NewMedia): Promise<MediaRecord> {
    if (this.failNextCreate) return Promise.reject(new Error("db down"));
    const row = { ...media, createdAt: new Date("2026-12-01T00:00:00Z") };
    this.rows.push(row);
    return Promise.resolve(row);
  }

  async findForActiveMember(mediaId: string, userId: string) {
    const row = this.rows.find((m) => m.id === mediaId);
    if (!row) return null;
    const family = await this.families.findForActiveMember(
      row.familyId,
      userId
    );
    return family ? row : null;
  }
}

class InMemoryStorage extends FileStorage {
  readonly files = new Map<string, Uint8Array>();
  private counter = 0;

  save(bytes: Uint8Array) {
    const key = `key-${++this.counter}`;
    this.files.set(key, bytes);
    return Promise.resolve(key);
  }

  open(key: string) {
    const bytes = this.files.get(key);
    return Promise.resolve(bytes ? Readable.from([Buffer.from(bytes)]) : null);
  }

  remove(key: string) {
    this.files.delete(key);
    return Promise.resolve();
  }

  list() {
    return Promise.resolve([]);
  }
}

class RecordingSanitizer extends ImageSanitizer {
  readonly calls: Array<{ bytes: Uint8Array; type: ImageMimeType }> = [];

  reencode(bytes: Uint8Array, type: ImageMimeType): Promise<CleanImage> {
    this.calls.push({ bytes, type });
    return Promise.resolve({ bytes: CLEAN, width: 4, height: 3 });
  }
}

async function readAll(stream: Readable): Promise<Buffer> {
  const chunks: Buffer[] = [];
  for await (const chunk of stream) chunks.push(Buffer.from(chunk));
  return Buffer.concat(chunks);
}

function setup() {
  const families = new FakeFamilyRepository();
  families.addMember(FAMILY, ALICE);
  families.addMember(FAMILY, BOB);
  families.addMember(OTHER_FAMILY, OUTSIDER);
  const policy = new FamilyAccessPolicy(families);
  const media = new InMemoryMedia(families);
  const storage = new InMemoryStorage();
  const sanitizer = new RecordingSanitizer();
  const upload = new UploadMediaUseCase(
    policy,
    media,
    storage,
    sanitizer,
    new FakeIdGenerator()
  );
  const registry = new AttachmentAccessRegistry();
  const get = new GetMediaUseCase(policy, media, storage, registry);
  return { media, storage, sanitizer, upload, get, registry };
}

describe("UploadMediaUseCase", () => {
  it("stores only the re-encoded bytes, recorded against the uploader and family", async () => {
    const { upload, media, storage, sanitizer } = setup();

    const result = await upload.execute({
      callerId: ALICE,
      familyId: FAMILY,
      readFile: async () => JPEG,
    });

    expect(sanitizer.calls).toEqual([{ bytes: JPEG, type: "image/jpeg" }]);
    expect([...storage.files.values()]).toEqual([CLEAN]);
    expect(media.rows).toEqual([result]);
    expect(result).toMatchObject({
      familyId: FAMILY,
      uploaderId: ALICE,
      mimeType: "image/jpeg",
      sizeBytes: CLEAN.byteLength,
      width: 4,
      height: 3,
    });
  });

  it("returns 404 to someone outside the family without reading their file", async () => {
    const { upload, storage, sanitizer } = setup();
    const readFile = jest.fn(async () => JPEG);

    await expect(
      upload.execute({ callerId: OUTSIDER, familyId: FAMILY, readFile })
    ).rejects.toBeInstanceOf(NotFoundError);
    expect(readFile).not.toHaveBeenCalled();
    expect(sanitizer.calls).toHaveLength(0);
    expect(storage.files.size).toBe(0);
  });

  it("rejects a file over 10 MB", async () => {
    const { upload, storage } = setup();
    const big = new Uint8Array(MAX_MEDIA_BYTES + 1);
    big.set(JPEG);

    await expect(
      upload.execute({
        callerId: ALICE,
        familyId: FAMILY,
        readFile: async () => big,
      })
    ).rejects.toBeInstanceOf(PayloadTooLargeError);
    expect(storage.files.size).toBe(0);
  });

  it("rejects bytes that are not JPEG, PNG or WebP", async () => {
    const { upload, storage } = setup();
    const gif = new TextEncoder().encode("GIF89a....");

    await expect(
      upload.execute({
        callerId: ALICE,
        familyId: FAMILY,
        readFile: async () => gif,
      })
    ).rejects.toBeInstanceOf(UnsupportedMediaTypeError);
    expect(storage.files.size).toBe(0);
  });

  it("removes the stored file when the database insert fails", async () => {
    const { upload, media, storage } = setup();
    media.failNextCreate = true;

    await expect(
      upload.execute({
        callerId: ALICE,
        familyId: FAMILY,
        readFile: async () => JPEG,
      })
    ).rejects.toThrow("db down");
    expect(storage.files.size).toBe(0);
  });
});

/** An attaching module that answers the same verdict for every reader but [except]. */
class FixedAccess extends AttachmentAccess {
  constructor(
    private readonly verdict: AttachmentVerdict,
    private readonly except?: { userId: string; verdict: AttachmentVerdict }
  ) {
    super();
  }

  attachedAmong() {
    return Promise.resolve([]);
  }

  canRead(_mediaId: string, userId: string) {
    return Promise.resolve(
      this.except?.userId === userId ? this.except.verdict : this.verdict
    );
  }
}

describe("GetMediaUseCase", () => {
  async function uploaded(ctx: ReturnType<typeof setup>) {
    return ctx.upload.execute({
      callerId: ALICE,
      familyId: FAMILY,
      readFile: async () => JPEG,
    });
  }

  it("streams an unattached photo to its uploader only", async () => {
    const ctx = setup();
    const { id } = await uploaded(ctx);

    const download = await ctx.get.execute(ALICE, id);

    expect(download.mimeType).toBe("image/jpeg");
    expect(download.sizeBytes).toBe(CLEAN.byteLength);
    expect(await readAll(download.content)).toEqual(Buffer.from(CLEAN));
    await expect(ctx.get.execute(BOB, id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("lets the attaching module decide once the photo is attached", async () => {
    const ctx = setup();
    const { id } = await uploaded(ctx);
    ctx.registry.register(new FixedAccess("NOT_ATTACHED"));
    ctx.registry.register(
      new FixedAccess("DENIED", { userId: BOB, verdict: "ALLOWED" })
    );

    await expect(ctx.get.execute(BOB, id)).resolves.toMatchObject({
      mimeType: "image/jpeg",
    });
    // Attached somewhere Alice may not look: not even the uploader.
    await expect(ctx.get.execute(ALICE, id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("returns 404 to an outsider, an unknown id and a missing file alike", async () => {
    const ctx = setup();
    const { id, storageKey } = await uploaded(ctx);
    ctx.registry.register(new FixedAccess("ALLOWED"));

    await expect(ctx.get.execute(OUTSIDER, id)).rejects.toBeInstanceOf(
      NotFoundError
    );
    await expect(ctx.get.execute(ALICE, "nope")).rejects.toBeInstanceOf(
      NotFoundError
    );
    await ctx.storage.remove(storageKey);
    await expect(ctx.get.execute(ALICE, id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });
});
