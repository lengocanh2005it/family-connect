# 10. Team Assignment

| Role | Main modules | Demo deliverable |
|---|---|---|
| **M1 — Android Location & Map** | F04, F05–F10, PoC F23–F24, extras F25–F26, context F28–F29 | Map, manual sharing, session, accuracy/freshness, saved places, check-in |
| **M2 — Family & Moments** | F02, F03 UI, F08 UI, F11–F14 (F15 albums is P2) | Family management, QR invite, feed, post/upload, location tag, comments |
| **M3 — Chat, Privacy & Local-first** | F04 UI, F16–F19, F21–F22 | Group/DM chat, image/location message, inbox, drafts, offline UX, privacy controls |
| **M4 — Backend & Integration** | F01 backend, F02–F03 backend, NestJS modules in Clean Architecture, use cases + authorization policy, location/message/post endpoints, WebSocket gateway, storage | Prisma migrations, API security, idempotency, integration tests, Docker Compose deploy |

The week-by-week task list for each named member is in [10-work-plan.md](10-work-plan.md).

**No hard separation:** each member owns the UI and the API contract of their own module; M4 acts as reviewer and E2E tester alongside, so that a single backend owner does not become a bottleneck.

## 10.1. Interfaces to agree on early

| Contract | Collaboration | Outcome |
|---|---|---|
| Auth & Membership | M2 ↔ M4 | Which user belongs to which family, OWNER/MEMBER permissions |
| LocationSample / ShareSession | M1 ↔ M4 | Timestamps, accuracy, recipient ACL, expiration |
| Moment / Media | M2 ↔ M4 | Successful upload, create-post retry, private access |
| Conversation / Message | M3 ↔ M4 | Message ordering, idempotency, read permissions |
| Offline cache / Revoke | M1 + M3 ↔ M4 | No upload after a local stop, reconcile after reconnect |

---

# 11. Six-Week Roadmap

| Week | Android / UI | Backend | Exit criteria |
|---|---|---|---|
| **W1 — Feasibility** | PoC Maps + current location + Photo Picker; screen wireframes | NestJS skeleton + JWT auth, Prisma schema v0, Clean Architecture layer skeleton, `FamilyAccessPolicy` spike | Foreground GPS works on a real device; 2 accounts log in and join a family |
| **W2 — Foundation** | Family screen, invite QR, map marker, location consent | Family/invite/share tables + endpoints | Two devices in the same family; A shares a location, B views it |
| **W3 — Social** | Create Moment, photo upload, feed, comment/reaction | Private photo endpoint + membership check, posts/comments, pagination | A posts a photo with a place tag; B comments; cross-family access is blocked |
| **W4 — Communication** | Group chat, DM, location message, notification inbox | Message idempotency, conversation ACL, WebSocket gateway | Chat between two devices; send a location snapshot; no duplicates |
| **W5 — Reliability & Context** | Room drafts/outbox, stale UI, manual check-in, permission recovery | Retry semantics, revocation, retention, authorization tests | Demo offline, revoked share, permission denied, app restart |
| **W6 — Stabilize** | Test on 2–4 devices, fix UX, recording/demo; extras F25–F27 only if no P0/P1 blocker remains | Integration, security tests, backup/migrations | The demo is repeatable, with no remaining P0/P1 blocker |

**GO/NO-GO after W1:** if the Maps SDK or the location fix does not run on the team's devices, reduce the advanced GPS features but keep manual check-in and place tags. Do not build F23/F24 (or the extras F25–F27) before the P0/P1 flows are stable.
