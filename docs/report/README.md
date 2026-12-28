# Report

The chapters of the written report (issue #66), in reading order. Ngọc Anh compiles them (W5-N1).

| # | Chapter | Owner | State on 29 Dec 2026 |
|---|---|---|---|
| 1 | [Introduction](introduction.md) | Ngọc Anh | Draft |
| 2 | [The Android app](android-app.md) | Huy | Draft from the code; Huy must check it |
| 3 | [Backend, security and deployment](backend-and-security.md) | Ngọc Anh | Draft |
| 4 | [Location, Moments and pervasive computing](location-moments-context.md) | Tuấn Anh | Draft; says plainly that nothing was measured on phones; Tuấn Anh must check it |
| 5 | [Chat and real-time updates](chat-and-realtime.md) | Văn Bảo | Written |
| 6 | [Testing and results](testing-and-results.md) | Văn Bảo | Written; counts from `v1.0.0-rc9`; T01–T15 on emulators only |
| 7 | [Limits and future work](limits-and-future-work.md) | Văn Bảo | Written |

The Android limits and the update counts have their own report: [os-limits.md](os-limits.md) (Tuấn Anh). The slides text for the testing part is in [slides-testing-limits.md](slides-testing-limits.md).

## Before submission (Wed 30/12)

- [ ] Each owner has read their chapter, corrected it and can explain it.
- [ ] Two people who did not write a chapter have read it.
- [x] Every `TBD`, `TODO` and `PENDING` is resolved. What was not measured on real phones is now stated as not measured.
- [ ] Optional: if T01–T15 (#61, #64) or the F29 comparison (#102) are run on real phones, their results replace those statements in chapters 4 and 6, the slides and `os-limits.md`.
- [ ] If `v1.0.0` is tagged from a commit later than `6ce32a69`, the counts in chapter 6 are read again from its CI run.
- [ ] Draft notes at the top of the chapters are removed, and the course's rules on declaring the use of AI are followed.
- [ ] Screenshots are taken from the final build.
