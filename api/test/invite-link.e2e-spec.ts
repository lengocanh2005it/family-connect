import { createHash } from "node:crypto";
import { runInNewContext } from "node:vm";
import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { configureApp } from "../src/configure-app.js";
import { InviteLinkModule } from "../src/modules/invite-link/invite-link.module.js";

const FINGERPRINT = Array.from({ length: 32 }, () => "AB").join(":");
const CODE = "7K3M9QX2ABCDEFGH";

const sha256 = (value: string) =>
  `'sha256-${createHash("sha256").update(value).digest("base64")}'`;

function inline(html: string, tag: "script" | "style"): string {
  const match = html.match(new RegExp(`<${tag}>([\\s\\S]*?)</${tag}>`));
  if (!match) throw new Error(`no <${tag}>`);
  return match[1];
}

/** Runs the page's script against a stub DOM for a given fragment and records what it did. */
function runPageScript(script: string, hash: string) {
  const elements: Record<
    string,
    { hidden: boolean; textContent: string; href: string }
  > = {};
  const element = (id: string) =>
    (elements[id] ??= { hidden: true, textContent: "", href: "#" });
  const requests: string[] = [];
  runInNewContext(script, {
    location: { hash },
    document: { getElementById: element },
    decodeURIComponent,
    fetch: (url: string) => requests.push(url),
    XMLHttpRequest: function () {
      requests.push("xhr");
    },
    navigator: { sendBeacon: (url: string) => requests.push(url) },
  });
  return { element, requests };
}

describe("invite link routes (W3-N6)", () => {
  let app: NestFastifyApplication;
  let url: string;
  const saved = { ...process.env };

  beforeAll(async () => {
    // Old or missing app headers must not block a browser or Android's verifier.
    process.env.MIN_SUPPORTED_APP_VERSION = "99.0.0";
    process.env.ANDROID_APP_PACKAGE = "com.familyconnect.app";
    process.env.ANDROID_APP_SHA256_FINGERPRINTS = FINGERPRINT;
    process.env.APP_DOWNLOAD_URL = "https://example.com/familyconnect.apk";
    const module = await Test.createTestingModule({
      imports: [InviteLinkModule],
    }).compile();
    app = module.createNestApplication<NestFastifyApplication>(
      new FastifyAdapter()
    );
    configureApp(app);
    await app.listen(0, "127.0.0.1");
    url = await app.getUrl();
  });

  afterAll(async () => {
    await app?.close();
    process.env = saved;
  });

  describe("GET /join", () => {
    it("serves the page without auth, version headers or a /v1 prefix", async () => {
      const response = await fetch(`${url}/join`);
      expect(response.status).toBe(200);
      expect(response.headers.get("content-type")).toBe(
        "text/html; charset=utf-8"
      );
      expect(await response.text()).toContain("Open in FamilyConnect");
      expect((await fetch(`${url}/v1/join`)).status).toBe(404);
    });

    it("sends a strict CSP that allows only the page's own inline script and style", async () => {
      const response = await fetch(`${url}/join`);
      const html = await response.text();
      const csp = response.headers.get("content-security-policy") ?? "";
      const directives = csp.split(";").map((value) => value.trim());

      expect(directives).toEqual(
        expect.arrayContaining([
          "default-src 'none'",
          `script-src ${sha256(inline(html, "script"))}`,
          `style-src ${sha256(inline(html, "style"))}`,
          "base-uri 'none'",
          "form-action 'none'",
          "frame-ancestors 'none'",
        ])
      );
      // No connect-src, so fetch, XHR and beacons are blocked by default-src 'none'.
      expect(csp).not.toMatch(/connect-src|unsafe-inline|unsafe-eval|https?:/);
      expect(html).not.toMatch(/<script[^>]+src=|<link[^>]+href=|<img/);
      expect(response.headers.get("referrer-policy")).toBe("no-referrer");
      expect(response.headers.get("x-content-type-options")).toBe("nosniff");
    });

    it("never needs the code in the request and never echoes a query", async () => {
      const plain = await (await fetch(`${url}/join`)).text();
      const withQuery = await (await fetch(`${url}/join?code=${CODE}`)).text();
      expect(withQuery).toBe(plain);
      expect(plain).not.toContain(CODE);
    });

    it("reads the code from the fragment in the browser and makes no request", async () => {
      const script = inline(
        await (await fetch(`${url}/join`)).text(),
        "script"
      );

      const valid = runPageScript(script, `#${CODE.toLowerCase()}`);
      expect(valid.element("valid").hidden).toBe(false);
      expect(valid.element("code").textContent).toBe("7K3M-9QX2-ABCD-EFGH");
      expect(valid.element("open").href).toBe(
        `familyconnect://join?code=${CODE}`
      );
      expect(valid.requests).toEqual([]);

      const invalid = runPageScript(script, "#%E0%A4%A");
      expect(invalid.element("invalid").hidden).toBe(false);
      expect(invalid.element("valid").hidden).toBe(true);
    });

    it("offers the configured https download link", async () => {
      expect(await (await fetch(`${url}/join`)).text()).toContain(
        'href="https://example.com/familyconnect.apk"'
      );
    });
  });

  describe("GET /.well-known/assetlinks.json", () => {
    it("serves the configured package and fingerprints as JSON", async () => {
      const response = await fetch(`${url}/.well-known/assetlinks.json`);
      expect(response.status).toBe(200);
      expect(response.headers.get("content-type")).toContain(
        "application/json"
      );
      expect(await response.json()).toEqual([
        {
          relation: ["delegate_permission/common.handle_all_urls"],
          target: {
            namespace: "android_app",
            package_name: "com.familyconnect.app",
            sha256_cert_fingerprints: [FINGERPRINT],
          },
        },
      ]);
    });
  });
});
