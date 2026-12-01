import { ValidationError } from "../../../shared/domain-error.js";
import type { MediaAccess } from "../application/media-access.port.js";
import { UnavailableMediaAccess } from "./unavailable-media-access.js";

describe("UnavailableMediaAccess", () => {
  it("rejects every photo with a validation error until #32 lands", async () => {
    const media: MediaAccess = new UnavailableMediaAccess();

    await expect(
      media.assertAttachable("media", "uploader", "family")
    ).rejects.toBeInstanceOf(ValidationError);
  });
});
