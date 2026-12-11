/**
 * Public invite links (W3-N6, #305).
 *
 * `GET /join` is the browser landing page for an invite link and
 * `GET /.well-known/assetlinks.json` is the Android App Links declaration.
 * Both are public and version-neutral, so they stay reachable from an old
 * app build and from installers. `startTestApp` enables the minimum app
 * version gate (2.0.0), so every request below deliberately sends no (or an
 * old) version header: each test goes red if `@SkipMinimumAppVersion` is
 * removed from its handler.
 *
 * The invite token itself only ever lives in the browser URL fragment. The
 * e2e runner cannot execute the page's JavaScript, so the client-side
 * handling is asserted on the served HTML/JS strings: it must read
 * `location.hash`, render the token with `textContent` (never `innerHTML`)
 * and call no API.
 */
import { startTestApp, type TestApp } from "./support/index.js";

const FINGERPRINTS_ENV = "APP_LINK_SHA256_FINGERPRINTS";
const oldBuildHeaders = {
  "X-Client-Platform": "android",
  "X-Client-Version": "0.0.1",
};

describe("public invite links", () => {
  let api: TestApp;
  const previousFingerprints = process.env[FINGERPRINTS_ENV];

  beforeAll(async () => {
    api = await startTestApp();
  });

  afterAll(async () => {
    await api?.close();
    if (previousFingerprints === undefined)
      delete process.env[FINGERPRINTS_ENV];
    else process.env[FINGERPRINTS_ENV] = previousFingerprints;
  });

  describe("GET /join", () => {
    it("serves the landing page without auth or version headers", async () => {
      const response = await fetch(`${api.url}/join`);
      expect(response.status).toBe(200);
      expect(response.headers.get("content-type")).toContain("text/html");

      const body = await response.text();
      // The deep link opens the app with the token in its URL fragment.
      expect(body).toContain("familyconnect://join#");
      // Client-side fragment handling, asserted as strings (see header).
      expect(body).toContain("location.hash");
      expect(body).toContain("textContent");
      expect(body).not.toContain("innerHTML");
      expect(body).not.toContain("fetch(");
      // Manual fallback for visitors without a usable fragment.
      expect(body).toContain("nhập mã");
    });

    it("stays reachable from an old app build", async () => {
      const response = await fetch(`${api.url}/join`, {
        headers: oldBuildHeaders,
      });
      expect(response.status).toBe(200);
    });
  });

  describe("GET /.well-known/assetlinks.json", () => {
    // The handler reads the env var per request, so the tests can set it
    // after boot instead of rebooting the app for each case.
    it("returns the App Links declaration with env fingerprints", async () => {
      process.env[FINGERPRINTS_ENV] = "aa:bb:cc, DD:EE:FF ";
      const response = await fetch(`${api.url}/.well-known/assetlinks.json`);
      expect(response.status).toBe(200);
      expect(await response.json()).toEqual([
        {
          relation: ["delegate_permission/common.handle_all_urls"],
          target: {
            namespace: "android_app",
            package_name: "com.familyconnect.app",
            sha256_cert_fingerprints: ["AA:BB:CC", "DD:EE:FF"],
          },
        },
      ]);
    });

    it("returns an empty fingerprint list when the env var is unset", async () => {
      delete process.env[FINGERPRINTS_ENV];
      const response = await fetch(`${api.url}/.well-known/assetlinks.json`);
      expect(response.status).toBe(200);
      const body = (await response.json()) as {
        target: { sha256_cert_fingerprints: string[] };
      }[];
      expect(body[0].target.sha256_cert_fingerprints).toEqual([]);
    });

    it("stays reachable from an old app build", async () => {
      const response = await fetch(`${api.url}/.well-known/assetlinks.json`, {
        headers: oldBuildHeaders,
      });
      expect(response.status).toBe(200);
    });
  });
});
