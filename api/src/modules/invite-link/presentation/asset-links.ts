/*
 * Digital Asset Links statement that lets Android verify the https://<host>/join app link (W3-N6).
 * Read from the environment, never from code: ANDROID_APP_PACKAGE and
 * ANDROID_APP_SHA256_FINGERPRINTS (comma-separated, debug and later release, W4-N4).
 * Either one unset gives an empty list, so the link simply opens the landing page.
 */

export type AssetLinkStatement = {
  relation: string[];
  target: {
    namespace: "android_app";
    package_name: string;
    sha256_cert_fingerprints: string[];
  };
};

const PACKAGE = /^[a-zA-Z][\w]*(\.[a-zA-Z][\w]*)+$/;
const FINGERPRINT = /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/;

/** Throws on a malformed value so a typo fails at startup instead of silently breaking verification. */
export function assetLinks(
  env: Record<string, string | undefined>
): AssetLinkStatement[] {
  const packageName = env.ANDROID_APP_PACKAGE?.trim();
  const fingerprints = (env.ANDROID_APP_SHA256_FINGERPRINTS ?? "")
    .split(",")
    .map((value) => value.trim().toUpperCase())
    .filter(Boolean);
  if (!packageName || fingerprints.length === 0) return [];
  if (!PACKAGE.test(packageName)) {
    throw new Error("ANDROID_APP_PACKAGE is not a valid package name");
  }
  for (const fingerprint of fingerprints) {
    if (!FINGERPRINT.test(fingerprint)) {
      throw new Error(
        "ANDROID_APP_SHA256_FINGERPRINTS must be colon-separated SHA-256 fingerprints"
      );
    }
  }
  return [
    {
      relation: ["delegate_permission/common.handle_all_urls"],
      target: {
        namespace: "android_app",
        package_name: packageName,
        sha256_cert_fingerprints: fingerprints,
      },
    },
  ];
}
