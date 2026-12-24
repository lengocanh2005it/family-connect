# Report

The chapters of the written report (issue #66), in reading order. Ngọc Anh compiles them (W5-N1).

| # | Chapter | Owner | State on 24 Dec 2026 |
|---|---|---|---|
| 1 | [Introduction](introduction.md) | Ngọc Anh | Draft |
| 2 | [The Android app](android-app.md) | Huy | Draft from the code; Huy must check it |
| 3 | [Backend, security and deployment](backend-and-security.md) | Ngọc Anh | Draft |
| 4 | [Location, Moments and pervasive computing](location-moments-context.md) | Tuấn Anh | Draft; device observations missing; Tuấn Anh must check it |
| 5 | [Chat and real-time updates](chat-and-realtime.md) | Văn Bảo | Written |
| 6 | [Testing and results](testing-and-results.md) | Văn Bảo | Written; real-device results missing |
| 7 | [Limits and future work](limits-and-future-work.md) | Văn Bảo | Written |

The slides text for the testing part is in [slides-testing-limits.md](slides-testing-limits.md).

## Before submission (Wed 30/12)

- [ ] Each owner has read their chapter, corrected it and can explain it.
- [ ] Two people who did not write a chapter have read it.
- [ ] T01–T15 on real phones are in chapter 6 (#61, #64).
- [ ] Observations on real phones are in chapter 4 (#63, #102), or the empty tables are replaced by a sentence that says they were not measured.
- [ ] The automated test counts in chapter 6 are measured again on `v1.0.0`.
- [ ] Every `TBD` and `PENDING` is resolved: `grep -rnE 'TBD|PENDING' docs/report`.
- [ ] Draft notes at the top of the chapters are removed, and the course's rules on declaring the use of AI are followed.
- [ ] Screenshots are taken from the final build.
