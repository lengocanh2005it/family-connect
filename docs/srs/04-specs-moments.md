# 04. Functional Specifications: Moments (F11–F15)

> Part of the functional specs. See also: [account & family](04-specs-account-family.md) · [location](04-specs-location.md) · [communication & privacy](04-specs-communication.md)

## F11 — Family Moments Feed (P1)

**Purpose:** a private feed for the members of a family.

**Main flow:** (1) Open the Feed; (2) load the newest posts with pagination; (3) view the photo, text, author, time and optional place; (4) open the details and interact.

**Exceptions:** empty feed, broken image, a post deleted while being viewed, network lost.

**Done when:** posts from other groups are never exposed; empty/loading/error states exist; more items are loaded only when needed.

## F12 — Create/Edit/Delete Moment + Photo Upload (P1)

**Purpose:** post daily photos and text.

**Main flow:** (1) Pick a photo with the Android Photo Picker; (2) enter a caption; (3) preview/compress if needed; (4) upload through the API to private storage (no public URL); (5) create the post; (6) let the author edit/delete it.

**Exceptions:** upload fails, creating the post fails after the photo uploaded successfully, file too large, network interrupted.

**Done when:** no file is stored publicly behind a guessable URL; orphaned photos are cleaned up; retries do not create duplicate posts.

## F13 — Attach Place & Time to Moment (P1)

**Purpose:** post "A moment in Da Lat at 15:00".

**Main flow:** (1) In Create Moment, choose Attach Place; (2) choose the current location or a manually picked place; (3) choose the remembered time (defaults to now, editable); (4) preview; (5) post.

**Exceptions:** location denied, the user does not want to reveal an exact address, the photo carries GPS metadata.

**Done when:** the place may be one the user picks themselves; it is **never claimed to be verified**; no GPS is attached by default; stripping sensitive photo metadata before upload is considered.

## F14 — Comments & Reactions (P1)

**Purpose:** interact with a moment.

**Main flow:** (1) Pick a post; (2) add/edit/delete your own comment; (3) add/change/remove a reaction; (4) update the counters; (5) notify through the Activity Inbox.

**Exceptions:** duplicate submit, post deleted, click spamming, offline request.

**Done when:** one user holds only one reaction of the chosen type at a time, per the business rule; permissions follow the family; a sensible retry state is shown.

## F15 — Albums / Filters (P2)

> **Status:** moved from P1 to P2 and not scheduled in the six-week plan (its time pays for F28 and F29). Recorded as future work unless the team is ahead.

**Purpose:** look back at moments by month or by place.

**Main flow:** (1) Open Albums; (2) filter by time, poster or place tag; (3) view the photo grid; (4) open a post's details.

**Exceptions:** a post without a location, a deleted photo, too many photos.

**Done when:** content is lazy-loaded; photos outside the family's scope are never exposed; the filters do not require the current GPS.
