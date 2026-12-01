import { Clock } from "../../../shared/clock.js";
import { NotFoundError } from "../../../shared/domain-error.js";
import {
  fakeFamilyAccess,
  fakeTransactionalNotifications,
  InMemoryCheckinRepository,
  InMemorySavedPlaceRepository,
} from "./fakes.js";
import { CheckinsUseCases } from "./checkins.use-cases.js";

const NOW = new Date("2026-12-09T08:00:00.000Z");
const clock: Clock = { now: () => NOW };

describe("CheckinsUseCases (F09)", () => {
  let places: InMemorySavedPlaceRepository;
  let checkins: InMemoryCheckinRepository;
  let ports: ReturnType<typeof fakeTransactionalNotifications>;
  let useCases: CheckinsUseCases;
  let home: string;
  let secret: string;

  beforeEach(async () => {
    places = new InMemorySavedPlaceRepository();
    checkins = new InMemoryCheckinRepository(places);
    ports = fakeTransactionalNotifications();
    useCases = new CheckinsUseCases(
      checkins,
      places,
      fakeFamilyAccess({ fam: ["anh", "bao"], other: ["outsider"] }),
      ports.transactions,
      ports.notifications,
      clock
    );
    const save = async (name: string, visibility: "SHARED" | "PRIVATE") =>
      (await places.createOnce({
        familyId: "fam",
        createdBy: "anh",
        requestId: crypto.randomUUID(),
        name,
        nameKey: name.toLowerCase(),
        lat: 10.5,
        lon: 106.5,
        visibility,
      }))!.place.id;
    home = await save("Home", "SHARED");
    secret = await save("Secret", "PRIVATE");
  });

  const checkIn = (overrides: object = {}) =>
    useCases.checkIn({
      callerId: "anh",
      familyId: "fam",
      placeId: home,
      requestId: crypto.randomUUID(),
      type: "IN",
      ...overrides,
    });

  it("records a MANUAL, UNVERIFIED check-in when no fix is sent", async () => {
    const { checkin, created } = await checkIn();
    expect(created).toBe(true);
    expect(checkin).toMatchObject({
      userId: "anh",
      placeId: home,
      type: "IN",
      source: "MANUAL",
      verification: "UNVERIFIED",
    });
  });

  it("is VERIFIED only by the server's check of a good fix", async () => {
    const fix = { lat: 10.5004, lon: 106.5, accuracy: 15, capturedAt: NOW };
    const { checkin } = await checkIn({ fix });
    expect(checkin.verification).toBe("VERIFIED");
    const far = { ...fix, lat: 10.6 };
    const { checkin: out } = await checkIn({ type: "OUT", fix: far });
    expect(out.verification).toBe("UNVERIFIED");
  });

  it("returns the stored check-in on a retry and notifies once", async () => {
    const requestId = crypto.randomUUID();
    const first = await checkIn({ requestId });
    const retry = await checkIn({ requestId });
    expect(retry).toEqual({ checkin: first.checkin, created: false });
    expect(checkins.rows).toHaveLength(1);
    expect(ports.notified).toEqual([
      {
        type: "CHECKIN_CREATED",
        familyId: "fam",
        actorId: "anh",
        entityId: first.checkin.id,
        occurredAt: first.checkin.createdAt,
      },
    ]);
  });

  it("rejects a requestId reused for a different check-in", async () => {
    const requestId = crypto.randomUUID();
    await checkIn({ requestId });
    await expect(checkIn({ requestId, type: "OUT" })).rejects.toMatchObject({
      code: "REQUEST_ID_REUSED",
    });
  });

  it("refuses a double check-in and a check-out without a check-in", async () => {
    await expect(checkIn({ type: "OUT" })).rejects.toMatchObject({
      code: "NOT_CHECKED_IN",
    });
    await checkIn();
    await expect(checkIn()).rejects.toMatchObject({
      code: "ALREADY_CHECKED_IN",
    });
    await checkIn({ type: "OUT" });
    await expect(checkIn({ type: "OUT" })).rejects.toMatchObject({
      code: "NOT_CHECKED_IN",
    });
  });

  it("lets a forgotten check-out be followed by a check-in elsewhere", async () => {
    await checkIn();
    await expect(checkIn({ placeId: secret })).resolves.toMatchObject({
      created: true,
    });
  });

  it("does not notify anyone about a check-in at a PRIVATE place", async () => {
    await checkIn({ placeId: secret });
    expect(ports.notified).toEqual([]);
  });

  it("answers 404 for a hidden place, an outsider and a guessed place", async () => {
    for (const overrides of [
      { callerId: "bao", placeId: secret },
      { callerId: "outsider" },
      { callerId: "outsider", familyId: "other" },
      { placeId: "missing" },
    ]) {
      await expect(checkIn(overrides)).rejects.toBeInstanceOf(NotFoundError);
    }
    expect(checkins.rows).toHaveLength(0);
  });

  describe("timeline", () => {
    it("pages newest first and hides other members' PRIVATE places", async () => {
      await checkIn();
      await checkIn({ placeId: secret });
      await checkIn({ callerId: "bao" });

      const page = await useCases.timeline("bao", "fam", { limit: 1 });
      expect(page.items.map((c) => [c.userId, c.placeName])).toEqual([
        ["bao", "Home"],
      ]);
      const next = await useCases.timeline("bao", "fam", {
        limit: 5,
        cursor: page.nextCursor!,
      });
      expect(next.items.map((c) => [c.userId, c.placeName])).toEqual([
        ["anh", "Home"],
      ]);
      expect(next.nextCursor).toBeNull();

      const own = await useCases.timeline("anh", "fam", {});
      expect(own.items).toHaveLength(3);
    });

    it("rejects a forged cursor and hides the family from outsiders", async () => {
      await expect(
        useCases.timeline("anh", "fam", { cursor: "not-a-cursor" })
      ).rejects.toMatchObject({ code: "VALIDATION_FAILED" });
      await expect(
        useCases.timeline("outsider", "fam", {})
      ).rejects.toBeInstanceOf(NotFoundError);
    });
  });
});
