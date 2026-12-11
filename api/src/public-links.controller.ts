import { Controller, Get, Header, VERSION_NEUTRAL } from "@nestjs/common";
import { ApiExcludeController } from "@nestjs/swagger";
import { SkipMinimumAppVersion } from "./presentation/min-app-version.guard.js";

// The invite token reaches this page only in the URL fragment, which the
// browser never sends to the server. The script below reads it, shows it
// chunked for manual entry, and deep-links into the app with the token in
// the custom scheme's fragment. It makes no network calls.
const JOIN_PAGE = `<!doctype html>
<html lang="vi">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Family Connect</title>
<style>
body { font-family: system-ui, sans-serif; margin: 0; display: grid; place-items: center; min-height: 100vh; }
main { max-width: 32rem; padding: 1.5rem; text-align: center; }
#token { font-size: 1.5rem; font-weight: 600; letter-spacing: 0.08em; }
#open-app { font-size: 1rem; padding: 0.75rem 1.5rem; border: 0; border-radius: 0.5rem; cursor: pointer; }
</style>
</head>
<body>
<main>
<h1>Family Connect</h1>
<section id="invite" hidden>
<p>Mã mời của bạn:</p>
<p id="token"></p>
<button id="open-app" type="button">Mở trong ứng dụng</button>
</section>
<p>Cài ứng dụng Family Connect rồi mở lại liên kết này, hoặc mở ứng dụng và nhập mã mời.</p>
</main>
<script>
(function () {
  var canonical = window.location.hash.slice(1).trim().replaceAll("-", "").toUpperCase();
  if (!/^[0-9A-HJKMNPQRSTVWXYZ]{16}$/.test(canonical)) return;
  document.getElementById("token").textContent = canonical.match(/.{4}/g).join("-");
  document.getElementById("invite").hidden = false;
  document.getElementById("open-app").addEventListener("click", function () {
    window.location.href = "familyconnect://join#" + canonical;
  });
})();
</script>
</body>
</html>`;

const ANDROID_PACKAGE = "com.familyconnect.app";

/** Comma-separated SHA-256 colon-hex fingerprints from the env, uppercased. */
function appLinkFingerprints(): string[] {
  return (process.env.APP_LINK_SHA256_FINGERPRINTS ?? "")
    .split(",")
    .map((value) => value.trim().toUpperCase())
    .filter(Boolean);
}

@ApiExcludeController()
@Controller({ version: VERSION_NEUTRAL })
export class PublicLinksController {
  @Get("join")
  @Header("content-type", "text/html; charset=utf-8")
  @SkipMinimumAppVersion
  join() {
    return JOIN_PAGE;
  }

  @Get(".well-known/assetlinks.json")
  @SkipMinimumAppVersion
  assetLinks() {
    return [
      {
        relation: ["delegate_permission/common.handle_all_urls"],
        target: {
          namespace: "android_app",
          package_name: ANDROID_PACKAGE,
          sha256_cert_fingerprints: appLinkFingerprints(),
        },
      },
    ];
  }
}
