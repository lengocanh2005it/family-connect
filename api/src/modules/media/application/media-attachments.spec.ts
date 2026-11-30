import { MediaAttachments } from "./media-attachments.js";
import { MediaRecord, MediaRepository, NewMedia } from "./media.ports.js";

const FAMILY = "family-1";
const OTHER_FAMILY = "family-2";
const ALICE = "alice";
const BOB = "bob";

const photo = (overrides: Partial<MediaRecord> = {}): MediaRecord => ({
  id: "media-1",
  familyId: FAMILY,
  uploaderId: ALICE,
  storageKey: "0".repeat(32),
  mimeType: "image/jpeg",
  sizeBytes: 10,
  width: 1,
  height: 1,
  createdAt: new Date(0),
  ...overrides,
});

/** Returns the photo to its family's active members (Alice and Bob). */
class OneFamilyMedia extends MediaRepository {
  constructor(private readonly rows: MediaRecord[]) {
    super();
  }

  create(_media: NewMedia): Promise<MediaRecord> {
    throw new Error("unused");
  }

  findForActiveMember(mediaId: string, userId: string) {
    const row = this.rows.find((m) => m.id === mediaId);
    const member = row?.familyId === FAMILY && [ALICE, BOB].includes(userId);
    return Promise.resolve(member ? row! : null);
  }
}

describe("MediaAttachments.isOwnedBy", () => {
  it("is true for the uploader, in the family the photo was uploaded to", async () => {
    const attachments = new MediaAttachments(new OneFamilyMedia([photo()]));

    await expect(attachments.isOwnedBy("media-1", ALICE, FAMILY)).resolves.toBe(
      true
    );
  });

  it.each([
    ["another member's photo", "media-1", BOB, FAMILY],
    [
      "the right photo, named with another family",
      "media-1",
      ALICE,
      OTHER_FAMILY,
    ],
    ["an unknown id", "nope", ALICE, FAMILY],
  ])("is false for %s", async (_name, mediaId, uploaderId, familyId) => {
    const attachments = new MediaAttachments(new OneFamilyMedia([photo()]));

    await expect(
      attachments.isOwnedBy(mediaId, uploaderId, familyId)
    ).resolves.toBe(false);
  });

  it("is false once the uploader has left the family", async () => {
    const attachments = new MediaAttachments(
      new OneFamilyMedia([photo({ uploaderId: "carol" })])
    );

    await expect(
      attachments.isOwnedBy("media-1", "carol", FAMILY)
    ).resolves.toBe(false);
  });
});
