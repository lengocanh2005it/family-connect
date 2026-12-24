import { Readable } from "node:stream";
import { avatarVersion } from "../../../shared/avatar-version.js";
import {
  NotFoundError,
  UnauthorizedError,
  ValidationError,
} from "../../../shared/domain-error.js";
import {
  AVATAR_SIZE_PX,
  GetAvatarUseCase,
  RemoveAvatarUseCase,
  SetAvatarUseCase,
} from "./avatar.use-cases.js";
import type { AvatarRepository } from "./avatar.repository.js";
import type { ImageSanitizerPort } from "./image-sanitizer.port.js";
import type { MediaStoragePort } from "./media-storage.port.js";

const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0]);

function setup(profileExists = true) {
  const files = new Map<string, Buffer>();
  const paths = new Map<string, string | null>();
  const sanitized: Array<[string, number | undefined]> = [];
  const storage: MediaStoragePort = {
    async save(buffer, extension) {
      const path = `file-${files.size + 1}.${extension}`;
      files.set(path, buffer);
      return path;
    },
    async openReadStream(path) {
      return Readable.from([files.get(path)!]);
    },
    async delete(path) {
      files.delete(path);
    },
  };
  const sanitizer: ImageSanitizerPort = {
    async sanitize(buffer, mimeType, squarePx) {
      sanitized.push([mimeType, squarePx]);
      return {
        buffer,
        mimeType,
        sizeBytes: buffer.length,
        width: 1,
        height: 1,
      };
    },
  };
  const avatars: AvatarRepository = {
    async replace(profileId, path) {
      if (profileExists) paths.set(profileId, path);
      return profileExists;
    },
    async findPathVisibleTo(profileId, callerId) {
      return profileId === callerId ? (paths.get(profileId) ?? null) : null;
    },
  };
  return {
    files,
    paths,
    sanitized,
    set: new SetAvatarUseCase(sanitizer, storage, avatars),
    remove: new RemoveAvatarUseCase(avatars),
    get: new GetAvatarUseCase(avatars, storage),
  };
}

describe("Profile picture use cases", () => {
  it("stores a square JPEG and returns a version that hides the path", async () => {
    const { set, paths, sanitized } = setup();
    const version = await set.execute("p1", jpeg);
    expect(sanitized).toEqual([["image/jpeg", AVATAR_SIZE_PX]]);
    expect(version).toBe(avatarVersion(paths.get("p1")!));
    expect(version).not.toContain("file-1");
  });

  it("refuses a file that is not an image and stores nothing", async () => {
    const { set, files } = setup();
    await expect(
      set.execute("p1", Buffer.from("not an image"))
    ).rejects.toBeInstanceOf(ValidationError);
    expect(files.size).toBe(0);
  });

  it("deletes the new file when the Profile is gone", async () => {
    const { set, files } = setup(false);
    await expect(set.execute("p1", jpeg)).rejects.toBeInstanceOf(
      UnauthorizedError
    );
    expect(files.size).toBe(0);
  });

  it("answers the same 404 for a hidden, a removed and a missing picture", async () => {
    const { set, remove, get } = setup();
    await set.execute("p1", jpeg);
    await expect(get.execute("p1", "p1")).resolves.toBeInstanceOf(Readable);
    await expect(get.execute("p2", "p1")).rejects.toBeInstanceOf(NotFoundError);
    await expect(get.execute("p2", "p2")).rejects.toBeInstanceOf(NotFoundError);
    await remove.execute("p1");
    await expect(get.execute("p1", "p1")).rejects.toBeInstanceOf(NotFoundError);
  });
});
