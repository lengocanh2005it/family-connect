# 02. Feature Catalog and Ownership

| ID | Feature | Priority | Primary owner |
|---|---|---|---|
| F01 | Authentication & Account Profile | P0 | M4 + M2 |
| F02 | Family Creation & Member Management | P0 | M2 + M4 |
| F03 | Secure Family Invitation / Join | P0 | M2 + M4 |
| F04 | Permissions & Privacy Onboarding | P0 | M1 + M3 |
| F05 | Family Map & Member Location Cards | P0 | M1 |
| F06 | Manual Location Sharing / Stop Sharing | P0 | M1 + M4 |
| F07 | Session-based Location Sharing | P1 | M1 |
| F08 | Saved Places (Home / School / Favorites) | P1 | M1 + M2 |
| F09 | Manual Check-in / Check-out | P1 | M1 + M2 |
| F10 | Location Freshness & Availability Status | P0 | M1 + M4 |
| F11 | Family Moments Feed | P1 | M2 |
| F12 | Create/Edit/Delete Moment + Photo Upload | P1 | M2 + M4 |
| F13 | Optional Place & Time Attachment on Moments | P1 | M2 + M1 |
| F14 | Comments & Reactions | P1 | M2 + M4 |
| F15 | Family Photo Albums / Filters | P2 | M2 |
| F16 | Family Group Chat | P0 | M3 + M4 |
| F17 | Direct Messaging | P1 | M3 + M4 |
| F18 | Send Photo / Shared Location in Chat | P1 | M3 + M1 |
| F19 | In-app Notifications / Activity Inbox | P1 | M3 + M4 |
| F20 | Manual SOS / Help Message (no emergency guarantee) | P2 | M1 + M3 |
| F21 | Offline Cache, Drafts & Retry | P0 | M3 + M4 |
| F22 | Family Privacy & Content Visibility Controls | P0 | M3 + M4 |
| F23 | Geofence Arrival/Departure Detection | P2 | M1 |
| F24 | Background Sharing via Foreground Service | P2 | M1 |
| F25 | Battery Level on Member Card | P2 | M1 + M4 |
| F26 | "Arrived" One-tap Check-in + Chat Message | P2 | M1 + M3 |
| F27 | Quick Status | P2 | M2 + M4 |
| F28 | Context Panel | P1 | M1 |
| F29 | Adaptive Update Interval | P1 | M1 |
| F30 | App Language (English / Vietnamese) | P2 | M4 |

The roles M1–M4 are defined in [10. Team and Roadmap](10-team-and-roadmap.md).

**Final state (24 December 2026):** 28 of the 30 features are in the release build.

- **Not built:** F23. It is future work.
- **Opt-in proof of concept:** F24 is enabled in debug and release builds from current source. Testing on real devices is still pending (#259).
- **Built although first planned as extensions:** F15, F20, F25, F26 and F27.
- **Added on 24 December 2026:** F30 (#402), and profile pictures as part of F01 (#414).

Open parts and missing device checks are listed in [limits and future work](../report/limits-and-future-work.md).

**Scope decision (from planning):** F20, F23, F24, F25, F26 and F27 are extensions only. F25–F27 are cheap (about a day each) because they reuse existing endpoints and tables; they are built only when no P0/P1 blocker remains, and before F20/F23/F24. F15 (albums) moved from P1 to P2 and is not scheduled: its time pays for F28 and F29, which show context-aware behaviour, the core theme of the course. They must not be presented as core features until they exist and have been tested on real devices. The system still delivers full value through the map, manual/session sharing, check-in, moments, chat, notifications and offline support.
