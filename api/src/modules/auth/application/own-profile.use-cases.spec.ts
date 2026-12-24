import { UnauthorizedError } from "../../../shared/domain-error.js";
import {
  GetOwnProfileUseCase,
  UpdateOwnProfileUseCase,
  type OwnProfile,
  type OwnProfileRepository,
} from "./own-profile.use-cases.js";

const profile = {
  id: "profile-1",
  email: "profile@example.test",
  displayName: "Original name",
  avatarVersion: null,
};

function setup() {
  const profiles = new Map<string, OwnProfile>([[profile.id, profile]]);
  const repository: OwnProfileRepository = {
    async findProfile(id) {
      return profiles.get(id) ?? null;
    },
    async updateDisplayName(id, displayName) {
      const current = profiles.get(id);
      if (!current) return null;
      const updated = { ...current, displayName };
      profiles.set(id, updated);
      return updated;
    },
  };
  return {
    getProfile: new GetOwnProfileUseCase(repository),
    updateProfile: new UpdateOwnProfileUseCase(repository),
  };
}

describe("Own Profile use cases", () => {
  it("reads the caller's Profile and returns it after a rename", async () => {
    const { getProfile, updateProfile } = setup();
    await expect(getProfile.execute(profile.id)).resolves.toEqual(profile);
    const updated = { ...profile, displayName: "New name" };
    await expect(
      updateProfile.execute(profile.id, updated.displayName)
    ).resolves.toEqual(updated);
    await expect(getProfile.execute(profile.id)).resolves.toEqual(updated);
  });

  it("rejects reads and updates when the caller's Profile is missing", async () => {
    const { getProfile, updateProfile } = setup();
    await expect(getProfile.execute("missing")).rejects.toBeInstanceOf(
      UnauthorizedError
    );
    await expect(
      updateProfile.execute("missing", "New name")
    ).rejects.toBeInstanceOf(UnauthorizedError);
  });
});
