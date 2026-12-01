import { createHash } from "node:crypto";

/*
 * The invite link landing page (F03, W3-N6). The link is https://<host>/join#<code>: the code sits
 * in the URL fragment, which browsers never send, so neither this server, its access logs nor a chat
 * app's link-preview bot ever see it. The page reads the fragment in the browser, shows the code to
 * type, and offers to open the app. Its script makes no request (the CSP allows none), so the code
 * stays on the device.
 */

const STYLE = `
:root{color-scheme:light dark;--bg:#f6f7f9;--card:#fff;--text:#16181d;--muted:#5b6170;--accent:#2f6fed;--line:#dde1e8}
@media (prefers-color-scheme:dark){:root{--bg:#121418;--card:#1c1f26;--text:#eef0f4;--muted:#a3a9b6;--accent:#7aa5ff;--line:#2e333d}}
*{box-sizing:border-box}
body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;padding:16px;background:var(--bg);color:var(--text);font:16px/1.5 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
main{width:100%;max-width:400px;background:var(--card);border:1px solid var(--line);border-radius:16px;padding:24px}
h1{font-size:22px;margin:0 0 8px}
p{margin:0 0 16px;color:var(--muted)}
.code{font:600 24px/1.3 ui-monospace,Menlo,Consolas,monospace;letter-spacing:2px;text-align:center;padding:12px;border:1px dashed var(--line);border-radius:12px;margin:0 0 16px;word-break:break-all}
a.button{display:block;text-align:center;text-decoration:none;font-weight:600;padding:12px;border-radius:12px;margin:0 0 8px}
a.primary{background:var(--accent);color:#fff}
a.secondary{border:1px solid var(--line);color:var(--text)}
[hidden]{display:none!important}
`.trim();

// Same canonical form as the API and the app: ignore case, spaces and hyphens; O reads as 0, I and L as 1.
const SCRIPT = `
(function () {
  var raw = location.hash.slice(1);
  try { raw = decodeURIComponent(raw); } catch (e) { raw = ""; }
  var code = raw.toUpperCase().replace(/[\\s-]/g, "").replace(/O/g, "0").replace(/[IL]/g, "1");
  if (!/^[0-9A-HJKMNP-TV-Z]{16}$/.test(code)) {
    document.getElementById("invalid").hidden = false;
    return;
  }
  document.getElementById("code").textContent = code.match(/.{4}/g).join("-");
  document.getElementById("open").href = "familyconnect://join?code=" + code;
  document.getElementById("valid").hidden = false;
})();
`.trim();

const sha256 = (value: string) =>
  `'sha256-${createHash("sha256").update(value).digest("base64")}'`;

/** Allows only this page's own inline style and script: no requests, frames, forms or plugins. */
export const JOIN_PAGE_CSP = [
  "default-src 'none'",
  `script-src ${sha256(SCRIPT)}`,
  `style-src ${sha256(STYLE)}`,
  "base-uri 'none'",
  "form-action 'none'",
  "frame-ancestors 'none'",
].join("; ");

const escapeAttribute = (value: string) =>
  value
    .replace(/&/g, "&amp;")
    .replace(/"/g, "&quot;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");

/** Only an absolute https URL is offered as the download link; anything else hides the button. */
export function downloadUrl(raw: string | undefined): string | undefined {
  if (!raw) return undefined;
  try {
    const url = new URL(raw);
    return url.protocol === "https:" ? url.toString() : undefined;
  } catch {
    return undefined;
  }
}

export function renderJoinPage(download: string | undefined): string {
  const downloadLink = download
    ? `<a class="button secondary" href="${escapeAttribute(download)}" rel="noopener noreferrer">Download the app</a>`
    : "";
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer">
<meta name="robots" content="noindex">
<title>Join a family on FamilyConnect</title>
<style>${STYLE}</style>
</head>
<body>
<main>
<h1>You're invited to a family</h1>
<div id="valid" hidden>
<p>Open the invite in FamilyConnect, or type this code on the Join a family screen.</p>
<div class="code" id="code"></div>
<a class="button primary" id="open" href="#">Open in FamilyConnect</a>
${downloadLink}
</div>
<div id="invalid" hidden>
<p>This link has no valid invite code. Ask the family owner to share the invite again.</p>
${downloadLink}
</div>
<noscript><p>Turn on JavaScript to see the invite code, or ask the family owner to read it to you.</p></noscript>
</main>
<script>${SCRIPT}</script>
</body>
</html>
`;
}
