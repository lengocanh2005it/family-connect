# 04. Functional Specifications: Account and Family (F01–F03)

> Convention: every feature has a **purpose**, **main flow**, **exceptions** and **acceptance criteria**. Features that depend on Android permissions or conditions carry their own notes.
>
> The full set of 29 features is split across four files:
> [account & family](04-specs-account-family.md) · [location](04-specs-location.md) · [moments](04-specs-moments.md) · [communication & privacy](04-specs-communication.md)

## F01 — Authentication & Account Profile (P0)

**Purpose:** one account that is used for every action inside the family.

**Main flow:** (1) Register with email, password, and display name. (2) Sign in. (3) View your Profile and edit your display name. (4) Keep the Auth Session alive. (5) Log out.

W1-N7 treats the Profile email as read-only. Avatar upload is future work.

For the internal demo, a Profile can sign in as soon as registration succeeds. Email verification is required before opening registration to the public.

**Exceptions:** duplicate email, wrong password, expired Auth Session, network error.

**Done when:** Each Auth Session can end independently. Once logout succeeds, the API rejects the session's credentials for reading Family data and refreshing tokens. The Profile endpoints let the signed-in caller view their own Profile and change its display name.

## F02 — Family Creation & Member Management (P0)

**Purpose:** create a private space for the family.

**Main flow:** (1) The user chooses Create Family; (2) enters a name; (3) the backend creates the family and the OWNER transactionally; (4) view/add/remove members according to permissions; (5) any member can leave on their own, while the OWNER must transfer ownership or dissolve the group.

**Exceptions:** a creation request ID reused with a different name, an Owner leaving without transferring ownership, a member removed while chatting.

**Done when:** Repeated taps or network retries for the same creation request produce one Family and one active OWNER membership. Cross-family access is rejected by the use case (403/404). A removed member loses access to new data as soon as the server processes the removal.

## F03 — Secure Family Invitation / Join (P0)

**Purpose:** invite members with a time-limited code or QR.

**Main flow:** (1) The OWNER creates a random invite; (2) the app shows the QR, a typed code and a shareable link (`https://<host>/join#<code>`, with the code in the URL fragment); (3) the recipient scans the QR, types the code or opens the link, logs in if needed, sees the family name and confirms; (4) the backend checks token/expiry/usage; (5) the recipient joins the group; (6) the invite stops being valid according to its configuration.

**Exceptions:** expired token, reused token, scanning the wrong group, entering a code when already a member, two concurrent requests, a link opened while logged out, a link opened on a device without the app (the landing page shows the code), a chat app that fetches the link to build a preview.

**Done when:** joining is idempotent; the raw token is never stored in logs; the app never creates a membership by editing local state; opening a link never joins by itself, the user must confirm the family name; the code travels in the URL fragment, so the server, its logs and link-preview bots never see it.
