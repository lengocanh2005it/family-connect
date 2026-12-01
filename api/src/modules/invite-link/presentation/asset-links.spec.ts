import { assetLinks } from "./asset-links.js";
import { downloadUrl } from "./join-page.js";

const FINGERPRINT = Array.from({ length: 32 }, () => "AB").join(":");

describe("assetLinks", () => {
  it("is empty when the package or the fingerprints are not configured", () => {
    expect(assetLinks({})).toEqual([]);
    expect(
      assetLinks({ ANDROID_APP_PACKAGE: "com.familyconnect.app" })
    ).toEqual([]);
    expect(
      assetLinks({ ANDROID_APP_SHA256_FINGERPRINTS: FINGERPRINT })
    ).toEqual([]);
  });

  it("lists every fingerprint, uppercased, for the configured package", () => {
    const debug = FINGERPRINT.toLowerCase();
    const release = Array.from({ length: 32 }, () => "01").join(":");
    expect(
      assetLinks({
        ANDROID_APP_PACKAGE: "com.familyconnect.app",
        ANDROID_APP_SHA256_FINGERPRINTS: ` ${debug} , ${release} `,
      })
    ).toEqual([
      {
        relation: ["delegate_permission/common.handle_all_urls"],
        target: {
          namespace: "android_app",
          package_name: "com.familyconnect.app",
          sha256_cert_fingerprints: [FINGERPRINT, release],
        },
      },
    ]);
  });

  it("refuses a malformed fingerprint or package at startup", () => {
    expect(() =>
      assetLinks({
        ANDROID_APP_PACKAGE: "com.familyconnect.app",
        ANDROID_APP_SHA256_FINGERPRINTS: "AB:CD",
      })
    ).toThrow("ANDROID_APP_SHA256_FINGERPRINTS");
    expect(() =>
      assetLinks({
        ANDROID_APP_PACKAGE: "not a package",
        ANDROID_APP_SHA256_FINGERPRINTS: FINGERPRINT,
      })
    ).toThrow("ANDROID_APP_PACKAGE");
  });
});

describe("downloadUrl", () => {
  it("accepts only an absolute https URL", () => {
    expect(downloadUrl("https://example.com/app.apk")).toBe(
      "https://example.com/app.apk"
    );
    expect(downloadUrl("http://example.com/app.apk")).toBeUndefined();
    expect(downloadUrl("javascript:alert(1)")).toBeUndefined();
    expect(downloadUrl("not a url")).toBeUndefined();
    expect(downloadUrl(undefined)).toBeUndefined();
  });
});
