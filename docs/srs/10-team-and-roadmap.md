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

# 11. Roadmap: 3-Week Build, 1-Week Finish, 1-Week Report

The team builds with AI coding agents, so the whole feature set is planned in three weeks (23/11 – 13/12/2026). The week after that is for understanding the code, testing, fixing and releasing, and the last week is for the report (submission on 30/12/2026). The detailed tasks per person are in [10-work-plan.md](10-work-plan.md).

| Week | Android / UI | Backend | Exit criteria |
|---|---|---|---|
| **W1 — Foundation and feasibility** (23/11) | App skeleton, network and session, PoC Maps + location + Photo Picker | Prisma, Auth, Family, Invite, `FamilyAccessPolicy`, location-sharing endpoints, chat core, CI, VPS | Foreground GPS works on 2 real devices; 2 accounts log in and join a family; a share can be started and read through the API |
| **W2 — Map, Moments, chat** (30/11) | Map, share + Stop, Family + QR, Create Moment, Feed, chat + DM, Room cache | Invite claim, revocation, photo storage, Moments, comments, WebSocket gateway, DM, staging deploy | Two devices in the same family; A shares a location, B views it; A posts a photo, B sees it; chat works |
| **W3 — Offline, privacy, places** (07/12) | Outbox/drafts/stale UI, F07 session, Settings/Privacy, saved places, check-in, Inbox, invite link, Context screen (F28) | Reactions, privacy, retention, saved places, check-in, notifications, cursor sync, `426`, adaptive policy (F29) | Everything in the Definition of Done exists. **Feature freeze 13/12.** |
| **W4 — Understand, test, fix, release** (14/12) | Device test matrix, fixes, code walkthroughs written as report chapters | Authorization review, T01–T15 run, final deploy, release APK, tag `v1.0.0` | Walkthroughs done; test results recorded; `v1.0.0` installs on 2 devices. **Code freeze 18/12** |
| **W5 — Report** (21/12) | Report, slides, demo video, rehearsal | OS-limits report, report, slides, rehearsal | Submit **Wed 30/12**; Thu 31/12 is slack. Extras: F27 is built, F25 and F26 are built with their device checks open, F30 (app language) was added |

**GO/NO-GO after W1 (Fri 27/11):** if the Maps SDK or the location fix does not run on the team's devices, reduce the advanced GPS features but keep manual check-in and place tags. Do not build F23/F24 (or the extras F25–F27) before the P0/P1 flows are stable.
