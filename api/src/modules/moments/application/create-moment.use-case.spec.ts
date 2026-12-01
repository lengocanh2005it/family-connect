import {
  ConflictError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  FakeClock,
  FakeFamilyRepository,
  FakeIdGenerator,
} from "../../location/application/fakes.js";
import { CreateMomentUseCase } from "./create-moment.use-case.js";
import { RecordingHints } from "./events.fakes.js";
import { MomentAttachmentAccess } from "./moment-attachment-access.js";
import { FakePhotos, InMemoryMoments } from "./moment.fakes.js";

const FAMILY = "family-1";
const OTHER_FAMILY = "family-2";
const ALICE = "alice";
const BOB = "bob";
const OUTSIDER = "mallory";
const NOW = new Date("2026-12-01T09:00:00Z");

function setup() {
  const families = new FakeFamilyRepository();
  families.addMember(FAMILY, ALICE);
  families.addMember(FAMILY, BOB);
  families.addMember(OTHER_FAMILY, OUTSIDER);
  families.addMember(OTHER_FAMILY, ALICE);
  const policy = new FamilyAccessPolicy(families);
  const moments = new InMemoryMoments(families);
  const photos = new FakePhotos();
  const hints = new RecordingHints();
  photos.add("photo-a", ALICE, FAMILY);
  photos.add("photo-b", ALICE, FAMILY);
  photos.add("photo-bob", BOB, FAMILY);
  photos.add("photo-other", ALICE, OTHER_FAMILY);
  const create = new CreateMomentUseCase(
    policy,
    moments,
    photos,
    new FakeIdGenerator(),
    new FakeClock(NOW),
    hints
  );
  const access = new MomentAttachmentAccess(moments, policy);
  return { moments, create, access, hints };
}

const post = (overrides: Record<string, unknown> = {}) => ({
  callerId: ALICE,
  familyId: FAMILY,
  requestId: "req-1",
  mediaIds: ["photo-a"],
  ...overrides,
});

describe("CreateMomentUseCase", () => {
  it("posts photos, caption and a user-picked place for the caller", async () => {
    const { create } = setup();

    const { moment, created } = await create.execute(
      post({
        mediaIds: ["photo-b", "photo-a"],
        caption: "  Breakfast  ",
        place: { label: "Da Lat", lat: 11.94, lon: 108.44 },
        momentAt: new Date("2026-11-30T08:00:00Z"),
      })
    );

    expect(created).toBe(true);
    expect(moment).toMatchObject({
      familyId: FAMILY,
      authorId: ALICE,
      caption: "Breakfast",
      place: { label: "Da Lat", lat: 11.94, lon: 108.44 },
      mediaIds: ["photo-b", "photo-a"],
      momentAt: new Date("2026-11-30T08:00:00Z"),
    });
  });

  it("defaults the time to now and attaches no place unless asked", async () => {
    const { create } = setup();

    const { moment } = await create.execute(post({ caption: "  " }));

    expect(moment).toMatchObject({ caption: null, place: null, momentAt: NOW });
  });

  it("returns the first moment when the same requestId is retried", async () => {
    const { create, moments } = setup();
    const first = await create.execute(post());

    const retry = await create.execute(post({ caption: "edited on retry" }));

    expect(retry).toEqual({ moment: first.moment, created: false });
    expect(moments.rows).toHaveLength(1);
  });

  it("rejects a requestId reused for another family or other photos", async () => {
    const { create } = setup();
    await create.execute(post());

    await expect(
      create.execute(post({ mediaIds: ["photo-b"] }))
    ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });
    await expect(
      create.execute(
        post({ familyId: OTHER_FAMILY, mediaIds: ["photo-other"] })
      )
    ).rejects.toMatchObject({ code: "REQUEST_ID_CONFLICT" });
  });

  it("returns 404 to an outsider before looking at anything else", async () => {
    const { create, moments } = setup();

    await expect(
      create.execute(
        post({ callerId: OUTSIDER, place: { label: "x", lat: 1 } })
      )
    ).rejects.toBeInstanceOf(NotFoundError);
    expect(moments.rows).toHaveLength(0);
  });

  it.each([
    ["another member's photo", "photo-bob"],
    ["a photo from another family", "photo-other"],
    ["an unknown photo", "nope"],
  ])("returns 404 for %s", async (_name, mediaId) => {
    const { create, moments } = setup();

    await expect(
      create.execute(post({ mediaIds: ["photo-a", mediaId] }))
    ).rejects.toBeInstanceOf(NotFoundError);
    expect(moments.rows).toHaveLength(0);
  });

  it("rejects a photo that already belongs to another moment", async () => {
    const { create } = setup();
    await create.execute(post());

    await expect(
      create.execute(post({ requestId: "req-2" }))
    ).rejects.toBeInstanceOf(ConflictError);
  });

  it.each([
    ["half a point", { place: { label: "Home", lat: 10 } }],
    [
      "a time in the future",
      { momentAt: new Date(NOW.getTime() + 6 * 60_000) },
    ],
  ])("rejects %s", async (_name, overrides) => {
    const { create } = setup();

    await expect(create.execute(post(overrides))).rejects.toBeInstanceOf(
      ValidationError
    );
  });

  it("returns 404 when the moment of a retried requestId was deleted", async () => {
    const { create, moments } = setup();
    await create.execute(post());
    moments.rows[0]!.deletedAt = NOW;

    await expect(create.execute(post())).rejects.toBeInstanceOf(NotFoundError);
  });
});

describe("MomentAttachmentAccess", () => {
  it("lets every active member of the moment's family read its photos", async () => {
    const { create, access } = setup();
    await create.execute(post());

    await expect(access.canRead("photo-a", BOB)).resolves.toBe("ALLOWED");
    await expect(access.canRead("photo-a", OUTSIDER)).resolves.toBe("DENIED");
  });

  it("is not involved with a photo no moment uses", async () => {
    const { access } = setup();

    await expect(access.canRead("photo-a", BOB)).resolves.toBe("NOT_ATTACHED");
  });

  it("hides the photos of a deleted moment from everyone", async () => {
    const { create, access, moments } = setup();
    await create.execute(post());
    moments.rows[0]!.deletedAt = NOW;

    await expect(access.canRead("photo-a", ALICE)).resolves.toBe("DENIED");
  });
});

describe("moment.created hint (#28)", () => {
  it("goes to the family room once, on the real insert only", async () => {
    const { create, hints } = setup();
    const first = await create.execute(post());
    await create.execute(post());
    expect(hints.toFamily).toEqual([
      {
        familyId: FAMILY,
        hint: {
          type: "moment.created",
          familyId: FAMILY,
          momentId: first.moment.id,
          occurredAt: NOW,
        },
      },
    ]);
  });

  it("is not sent when the post is refused", async () => {
    const { create, hints } = setup();
    await expect(
      create.execute(post({ callerId: OUTSIDER }))
    ).rejects.toBeInstanceOf(NotFoundError);
    expect(hints.toFamily).toEqual([]);
  });
});
