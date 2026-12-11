---
status: accepted
---

# Shareable Family Invite Link and preview

A Family Owner can offer a Family Invite through a shareable link instead of only by QR or a typed Family Invite Token. Issue #52 splits this into the Family Invite Preview API (W3-N5), the public landing and App Link routes (W3-N6), and Android link handling (W3-N7). See [issue #52](https://github.com/lengocanh2005it/family-connect/issues/52).

The token travels only in the URL fragment (`https://<api-host>/join#<token>`, and `familyconnect://join#<token>` from the landing page into the app), so it never reaches the server, proxy or access logs, link-preview bots, or chat unfurlers — the same principle as ADR 0003. Nothing generated puts the token in a query string, although parsers may accept a query or raw token as a fallback. QR codes keep encoding the raw token.

`POST /v1/invites/preview` requires a JWT, like claim, and is read-only: it never consumes the invite. It returns the Family name, inviter name, and expiry only for a valid invite, with its own rate limit (20 per IP and 10 per Profile per 900s). Errors mirror claim — 404 for an unknown token, `410 INVITE_UNAVAILABLE` for expired, revoked, or issuer-deleted invites, `409 INVITE_ALREADY_USED` for used ones — and preview does not check `ALREADY_IN_FAMILY`; claim decides that and leaves the invite unused on conflict. Any authenticated Profile may preview, because the token itself is the credential and the caller is not a Family Member yet, so preview bypasses `FamilyAccessPolicy` like claim does.

The link host is the API host serving the request (sandbox in staging, the production API host in prod); no separate apex domain is introduced. `/join` (a static page that shows the token from the fragment and instructions, without calling preview) and `/.well-known/assetlinks.json` (fingerprints from the `APP_LINK_SHA256_FINGERPRINTS` env list) are the only public routes besides `/health`, and both skip the minimum-app-version gate. In Week 3 only debug fingerprints are served; the release fingerprint arrives with W4-N4, so verified App Links work in Week 3 only for debug builds configured on staging, with the landing page, app button, and typed token as fallback elsewhere.

## Considered options

- Public (unauthenticated) preview: rejected. Anyone holding or guessing a token would learn the Family and inviter names before having an account, and per-Profile rate limiting would be meaningless. The cost is that a logged-out recipient must sign in or register — keeping the pending token across that flow — before seeing the Family name.
- Token in the query string (`/join?token=...`): rejected. Query strings land in proxy and access logs and chat link previews, which is exactly what the fragment avoids.
- A dedicated apex domain for prettier links: rejected for now. It adds DNS, certificate, and hosting scope in Week 3, while the API host already serves `/join` and `assetlinks.json` behind the existing Caddy catch-all.

## Consequences

- The landing page can never show the Family or inviter name; it shows only the token and how to continue in the app. Names appear only in the app, after sign-in, via preview.
- The link host is part of the contract once links are shared: Android's verified intent filter must match the host the app was built for, so staging and production verify against different builds.
- Preview is a new token oracle, bounded by the separate rate limits above and the token's 80-bit space; it must never log the token, and the endpoint carries the outsider/guard-break tests required for sensitive routes.
