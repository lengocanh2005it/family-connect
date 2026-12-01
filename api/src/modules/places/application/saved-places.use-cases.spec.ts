import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
} from "../../../shared/domain-error.js";
import {
  fakeFamilyAccess,
  fakeTransactionalNotifications,
  InMemoryCheckinRepository,
  InMemorySavedPlaceRepository,
} from "./fakes.js";
import { SavedPlacesUseCases } from "./saved-places.use-cases.js";

// Synthetic coordinates only.
const HOME = {
  name: "Home",
  lat: 10.5,
  lon: 106.5,
  visibility: "SHARED" as const,
};

describe("SavedPlacesUseCases (F08)", () => {
  let places: InMemorySavedPlaceRepository;
  let checkins: InMemoryCheckinRepository;
  let ports: ReturnType<typeof fakeTransactionalNotifications>;
  let useCases: SavedPlacesUseCases;

  beforeEach(() => {
    places = new InMemorySavedPlaceRepository();
    checkins = new InMemoryCheckinRepository(places);
    ports = fakeTransactionalNotifications();
    useCases = new SavedPlacesUseCases(
      places,
      fakeFamilyAccess({ fam: ["anh", "bao"], other: ["outsider"] }),
      checkins,
      ports.transactions,
      ports.notifications
    );
  });

  const create = (callerId: string, overrides: object = {}) =>
    useCases.create({
      callerId,
      familyId: "fam",
      requestId: crypto.randomUUID(),
      ...HOME,
      ...overrides,
    });

  it("saves a place for an active member, owned by the caller", async () => {
    const { place, created } = await create("anh");
    expect(created).toBe(true);
    expect(place).toMatchObject({ familyId: "fam", createdBy: "anh", ...HOME });
  });

  it("returns the stored place for a retried requestId", async () => {
    const requestId = crypto.randomUUID();
    const first = await create("anh", { requestId });
    const retry = await create("anh", { requestId });
    expect(retry).toEqual({ place: first.place, created: false });
    expect(places.rows).toHaveLength(1);
  });

  it("rejects a second place of the same creator with the same name", async () => {
    await create("anh");
    await expect(create("anh", { name: "  hOME " })).rejects.toMatchObject({
      code: "PLACE_NAME_TAKEN",
    });
    // Another member may use the same name.
    await expect(create("bao")).resolves.toMatchObject({ created: true });
  });

  it("hides the family from a non-member", async () => {
    await expect(create("outsider")).rejects.toBeInstanceOf(NotFoundError);
    await expect(useCases.list("outsider", "fam")).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("lists shared places and only the caller's own private ones", async () => {
    await create("anh", { name: "Anh secret", visibility: "PRIVATE" });
    await create("bao", { name: "Bao secret", visibility: "PRIVATE" });
    await create("bao", { name: "School" });
    const names = (await useCases.list("anh", "fam")).map(({ name }) => name);
    expect(names.sort()).toEqual(["Anh secret", "School"]);
  });

  describe("update and delete", () => {
    it("lets the creator rename, move and change visibility", async () => {
      const { place } = await create("anh");
      const updated = await useCases.update({
        callerId: "anh",
        familyId: "fam",
        placeId: place.id,
        changes: { name: "Grandma", lat: -10, visibility: "PRIVATE" },
      });
      expect(updated).toMatchObject({ name: "Grandma", lat: -10, lon: 106.5 });
      expect(updated.visibility).toBe("PRIVATE");
    });

    it("rejects a rename onto another of the creator's names", async () => {
      await create("anh", { name: "School" });
      const { place } = await create("anh");
      await expect(
        useCases.update({
          callerId: "anh",
          familyId: "fam",
          placeId: place.id,
          changes: { name: "school" },
        })
      ).rejects.toBeInstanceOf(ConflictError);
    });

    it("refuses another member on a shared place with 403", async () => {
      const { place } = await create("anh");
      const command = { callerId: "bao", familyId: "fam", placeId: place.id };
      await expect(
        useCases.update({ ...command, changes: { name: "Mine" } })
      ).rejects.toBeInstanceOf(ForbiddenError);
      await expect(useCases.delete(command)).rejects.toBeInstanceOf(
        ForbiddenError
      );
    });

    it("answers 404 for someone else's private place, another family or a guessed id", async () => {
      const { place } = await create("anh", { visibility: "PRIVATE" });
      for (const command of [
        { callerId: "bao", familyId: "fam", placeId: place.id },
        { callerId: "outsider", familyId: "other", placeId: place.id },
        { callerId: "anh", familyId: "fam", placeId: "missing" },
      ]) {
        await expect(useCases.delete(command)).rejects.toBeInstanceOf(
          NotFoundError
        );
      }
      expect(places.rows).toHaveLength(1);
    });

    it("deletes the creator's place", async () => {
      const { place } = await create("anh");
      await useCases.delete({
        callerId: "anh",
        familyId: "fam",
        placeId: place.id,
      });
      expect(places.rows).toHaveLength(0);
    });

    it("removes the notifications of check-ins at a deleted place", async () => {
      const { place } = await create("anh");
      const checkin = await checkins.insert({
        familyId: "fam",
        userId: "bao",
        placeId: place.id,
        requestId: crypto.randomUUID(),
        type: "IN",
        verification: "UNVERIFIED",
      });
      const command = { callerId: "anh", familyId: "fam", placeId: place.id };
      await useCases.delete(command);
      expect(ports.deleted).toEqual([checkin.id]);
    });

    it("removes other members' check-in notifications when a SHARED place turns PRIVATE", async () => {
      const { place } = await create("anh");
      const checkin = await checkins.insert({
        familyId: "fam",
        userId: "bao",
        placeId: place.id,
        requestId: crypto.randomUUID(),
        type: "IN",
        verification: "UNVERIFIED",
      });
      const command = { callerId: "anh", familyId: "fam", placeId: place.id };
      await useCases.update({ ...command, changes: { name: "Renamed" } });
      expect(ports.deleted).toEqual([]);
      await useCases.update({ ...command, changes: { visibility: "PRIVATE" } });
      // The creator still sees the place, so she keeps hers.
      expect(ports.deleted).toEqual([`${checkin.id} except anh`]);
      await useCases.update({ ...command, changes: { name: "Again" } });
      expect(ports.deleted).toHaveLength(1);
    });
  });
});
