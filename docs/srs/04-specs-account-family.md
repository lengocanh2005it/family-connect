# 04. Functional Specifications: Account and Family (F01–F03)

> Convention: every feature has a **purpose**, **main flow**, **exceptions** and **acceptance criteria**. Features that depend on Android permissions or conditions carry their own notes.
>
> The full set of 30 features is split across four files:
> [account & family](04-specs-account-family.md) · [location](04-specs-location.md) · [moments](04-specs-moments.md) · [communication & privacy](04-specs-communication.md)

## F01 — Authentication & Account Profile (P0)

**Purpose:** one account that is used for every action inside the family.

**Main flow:** (1) Register with email, password, and display name. (2) Sign in. (3) View your Profile and edit your display name. (4) Keep the Auth Session alive. (5) Log out.

W1-N7 treats the Profile email as read-only. A user can choose, change and remove a profile picture (#414). The server strips EXIF and GPS and crops it to a 512 px square. Only the user and the active members of the same Family can load it; everyone else gets `404`.

For the internal demo, a Profile can sign in as soon as registration succeeds. Email verification is required before opening registration to the public.

**Exceptions:** duplicate email, wrong password, expired Auth Session, network error.

**Done when:** Each Auth Session can end independently. Once logout succeeds, the API rejects the session's credentials for reading Family data and refreshing tokens. The Profile endpoints let the signed-in caller view their own Profile and change its display name.

## F02 — Family Creation & Member Management (P0)

**Purpose:** create a private space for the family.

**Main flow:** (1) The user chooses Create Family; (2) enters a name; (3) the backend creates the family and the OWNER transactionally; (4) view/add/remove members according to permissions; (5) any member can leave on their own, while the OWNER must transfer ownership or dissolve the group. A Profile can have only one active Family Membership.

**Exceptions:** a creation request ID reused with a different name, a Profile already in a Family, an Owner leaving without transferring ownership, a member removed while chatting.

**Done when:** Repeated taps or network retries for the same creation request produce one Family and one active OWNER membership. A Profile never has more than one active Family Membership, including under concurrent requests. A new create request from a Profile already in a Family returns `409 ALREADY_IN_FAMILY` and creates nothing. Cross-family access is rejected by the use case (403/404). A removed member loses access to new data as soon as the server processes the removal.

### W2-N3 — Create and view a Family on Android (#18)

- Read the signed-in Profile's active Family and role from the Family list. The response contains zero or one Family. Family details use that Family ID and show the active members and their roles. After creation or a successful retry, open the Family returned by the API.
- The creation form takes a name. Keep the submitted name and its `requestId` across screen recreation, and disable submission while the request is in flight. After an uncertain result such as a timeout, let the Profile retry the same request. Hide Create Family when the refreshed list contains a Family. If the server returns `409 ALREADY_IN_FAMILY`, refresh the list and show the Family state instead of creating anything.
- If refreshing Family details returns `404`, clear the displayed members, show that the Family is unavailable, and offer to return to and refresh the Family list. Allow a retry after a network failure.

## F03 — Secure Family Invitation / Join (P0)

**Purpose:** invite members with a time-limited code or QR.

**Main flow:** A Family Owner creates a Family Invite from that Family's details. The recipient scans its QR in the app or enters the displayed code, then taps **Join family** to submit the claim. The server validates the invite and creates the Family Membership. In Week 3, the owner can also share a link (`https://<host>/join#<code>`), and the app previews the Family name before confirmation for scanned, typed and linked invites. Link recipients sign in if needed.

**Exceptions:** expired token, reused token, scanning the wrong group, entering a code when already a member, entering a code for another Family while already a member, two concurrent requests, a link opened while logged out, a link opened on a device without the app (the landing page shows the code), a chat app that fetches the link to build a preview.

**Done when:** The server owns Family Membership and handles idempotent claims. A Profile has at most one active Family Membership, even when two claims race. A claim for another Family returns `409 ALREADY_IN_FAMILY`, leaves the invite unused and changes no membership. A Profile with only an inactive membership may rejoin through an invite as a `MEMBER`, with temporary status cleared. Every join requires an explicit tap. The raw token stays out of logs. In Week 3, the recipient confirms the Family name before joining. The link carries its token in the fragment to keep it out of the landing page request, access logs and chat link previews.

### W2-N3 — Create and accept a Family Invite on Android (#19)

- Offer invite creation only to the Owner of the open Family and target that Family's ID. The Owner taps to create an invite. Keep the displayed invite while its screen remains active, including across configuration changes. When it expires, offer **New code**. A replacement leaves the previous invite usable until it expires or is consumed.
- The in-app QR contains the canonical Family Invite Token, and the screen also shows it in four groups of four characters for manual entry. Scanning fills the same form used for manual entry. Keep manual entry available if scanning is canceled or unavailable.
- In Week 2, the explicit **Join family** action submits the token. Hide Join when the refreshed Family list contains a Family. Keep the token in memory while the screen is open and disable submission while a request is in flight. After a timeout, allow retry with the same token even if it has since expired. Open the Family returned by the API on either `201` or `200`. On `409 ALREADY_IN_FAMILY`, refresh the Family list and leave the invite unused. After app restart, the Profile can check their Family list or scan again. Week 3 adds the server-provided Family name before confirmation.

### W1-N8 — Create a Family Invite

`POST /v1/families/:id/invites` accepts an optional `ttl` in whole seconds. The default is 900 seconds and the accepted range is 60–3600, inclusive. Invalid values return `400`.

Only an active `OWNER` can create a Family Invite. Check role and membership status atomically with the insert. An active `MEMBER` receives `403`. A missing Family, an outsider or an inactive membership receives the same `404`.

The response is `201` with `{ token, expiresAt }`, with `expiresAt` in UTC ISO 8601. The Family Invite Token contains 16 uppercase Crockford Base32 characters generated from 80 bits of cryptographically secure randomness. Store only the SHA-256 hash of the canonical token. Return the raw token only in the creation response and keep it out of logs.

QR, manual entry and the link fragment use the same token. The app can display the token in four groups of four characters. When claim is implemented, it accepts lowercase input and ignores hyphens, maps `O` to `0` and maps `I` and `L` to `1` before hashing.

Each successful POST creates an independent, single-use Family Invite. Retrying after a lost response creates another invite. The earlier invite can still be used until it expires or is consumed.

## F30 — App Language (English / Vietnamese) (P2)

**Purpose:** a person can use the whole app in English or Vietnamese and switch between them at any time.

**Main flow:** (1) On first launch, the app follows the phone's language (Vietnamese on a Vietnamese phone, English otherwise). (2) The person opens the language picker on the sign-in or register screen, or in Settings → Language. (3) They choose English or Tiếng Việt; the current one is marked. (4) The change applies at once and survives a restart and sign-out. (5) On Android 13+, the app also appears in the system's per-app language settings.

**Exceptions:** no choice made yet (follow the phone); switching while a screen is open (the screen re-renders in the new language); signing out (the choice is kept because it belongs to the phone, not to a Profile).

**Done when:** Every user-facing text, including accessibility labels, the location sharing notification and the Context Panel, comes from string resources with English and Vietnamese translations. Error messages, stored sharing warnings, relative ages, dates and decimal numbers follow the chosen language. Words the app writes for a member to send ("Arrived at …", Quick Status presets) are in the sender's language and stay that way for every reader. The app never shows the server's English error text. CI fails when a text is missing its Vietnamese translation.
