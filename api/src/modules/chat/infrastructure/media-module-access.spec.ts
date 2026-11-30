import { NotFoundError } from "../../../shared/domain-error.js";
import type { MediaAttachments } from "../../media/application/media-attachments.js";
import { MediaModuleAccess } from "./media-module-access.js";

function accessWith(owned: boolean) {
  const calls: unknown[][] = [];
  const attachments = {
    isOwnedBy: (...args: unknown[]) => {
      calls.push(args);
      return Promise.resolve(owned);
    },
  } as unknown as MediaAttachments;
  return { access: new MediaModuleAccess(attachments), calls };
}

describe("MediaModuleAccess", () => {
  it("lets the uploader attach their photo in its family", async () => {
    const { access, calls } = accessWith(true);

    await expect(
      access.assertAttachable("media", "uploader", "family")
    ).resolves.toBeUndefined();
    expect(calls).toEqual([["media", "uploader", "family"]]);
  });

  it("answers any other media id with not found", async () => {
    const { access } = accessWith(false);

    await expect(
      access.assertAttachable("media", "uploader", "family")
    ).rejects.toBeInstanceOf(NotFoundError);
  });
});
