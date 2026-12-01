# Slides: Testing, Results, Limits and Future Work

> Content for W5-B4 (issue #67). Author: Văn Bảo. Source chapters: `docs/report/testing-and-results.md` and `docs/report/limits-and-future-work.md` (W5-B2, PR #147).
> Placeholders `TBD (W4-B2 / W5-B1 device run)` are filled from the real-device runs. Automated numbers are from CI on 30 Nov 2026 (testing chapter, Section 3.1) and are replaced by the final `main` run. `<!-- PENDING: … -->` names the device run, release-day run or other member's part a line waits for. *(not on `main` yet)* marks work that is not merged.

## Where this part sits in the defense

- It follows the live demo (SRS Section 14, steps 1–10). Step 10 (an account from another family is rejected) leads straight into slide 2. <!-- PENDING: final deck order once Huy (W5-H3), Ngọc Anh (W5-N2) and Tuấn Anh (W5-T4) deliver their parts of the deck -->
- Section 14 sets no time budget per part. Proposed: about **5 minutes** for these 6 slides (about 50 seconds each). The rehearsal plan (`docs/defense/rehearsal-plan.md`, #154) times this block and the team confirms or changes the split there.
- Questions L1, L2, O1 and S1 of Section 15 (numbering from #154) are answered from slides 5 and 2; keep those slides one click away during the Q&A.

---

## Slide 1. How we test

- Four levels: unit, integration, end-to-end, two real phones
- Unit tests use in-memory fakes and a fixed clock
- End-to-end tests run the real app on real PostgreSQL
- Database reset before every test
- Every pull request: lint, types, tests, API contract check

**Visual:** test pyramid (Mermaid figure 2.1 of the testing chapter), with the manual T01–T15 run at the top.

**Speaker notes:** Our tests answer three questions: is the data private, is it correct when the network retries, and do the scenarios work on real phones? The first two run automatically on every pull request. We do not mock the database where it matters: uniqueness and concurrency are tested on real PostgreSQL, which is reset before every test so tests cannot affect each other. The third question needs people and phones, and that is the T01 to T15 run.

---

## Slide 2. Security tests that can fail

- The suite lists every route the server actually mounts
- A route missing from the security table fails CI
- Each route: member allowed, outsider gets `404`, guessed id gets `404`
- We removed each check once and watched the test go red
- Same `404` body for "not found" and "not yours"

**Visual:** a three-column table for one route (member `200`, outsider `404`, guessed id `404`), next to a red CI badge from a deliberately broken check.

**Speaker notes:** A security test written by hand only covers the routes someone remembered. Ours reads the list of routes from the running server, so a new endpoint without a security entry fails the build. For each route there is a control: a real member must not be refused, otherwise a typo in the URL would make the outsider test pass for the wrong reason. And we applied one rule from the team agreement: a security test must be able to fail. For every rule, the author removed the check once and confirmed the test went red. This is what the demo's step 10 showed live.

---

## Slide 3. Retries without duplicates, and a flaky test that was a real bug

- Every create carries a client key under a unique index
- Same message sent twice in parallel: one row, same id
- The audit found a race returning `500`; fixed and tested
- A test failing 1 run in 10 was a real upload bug
- Fixed in the server: 0 failures in 1000 runs

**Visual:** left, a sequence diagram of two identical sends meeting at the unique index; right, a before/after bar: 15/300 failures before, 0/1000 after.

**Speaker notes:** Mobile networks drop requests, so the app retries. Every create command carries a key chosen by the client, and the database refuses a second row with the same key. Our tests fire identical requests at the same moment and count the rows. Writing these tests found a real defect: under a race, location sharing answered 500 instead of returning the existing share. The second story is a flaky test. It failed about once in ten runs. Instead of retrying it, we found the cause: the server closed the connection while a large upload was still in progress, so the phone would see a network reset instead of a clear error. We fixed the server, not the test. Two more flaky tests turned out to be real bugs too: two clocks disagreeing in the sync code, and two threads racing to close the app's WebSocket.

---

## Slide 4. Results

- Automated: 234 unit, 19 integration, 202 end-to-end API tests and 162 Android tests, all passing (integration branch, 30 Nov). Update from the final `main` run.
- Every change checked for breaking API changes (`oasdiff`) and against recorded responses decoded by the app (golden contracts) <!-- PENDING: release:check against the previous release runs on the v1.0.0 release day (W4-B4, Văn Bảo) -->
- Real devices: TBD of 15 scenarios passed (W4-B2 / W5-B1 device run)
- Devices: TBD (W4-B2 / W5-B1 device run)
- Failures found and fixed: TBD (W4-B2 / W5-B1 device run)

**Visual:** a 15-cell grid T01–T15, each cell green, amber or red, with the two device names and Android versions underneath.

| T01 | T02 | T03 | T04 | T05 | T06 | T07 | T08 | T09 | T10 | T11 | T12 | T13 | T14 | T15 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD |

**Speaker notes:** These are the numbers from the final run on the production server with version 1.0.0. [Read the counts.] All of these run on every pull request; on release day we also compare the API with the previous release, and the app decodes recorded server responses with its own data classes. On real phones we ran the fifteen mandatory scenarios from the test plan. [Say how many passed, name any failure and its fix.] We do not claim a latency figure here; the measured capture-to-display times are in the pervasive computing part.

---

## Slide 5. Honest limits

- One server instance holds all live connections
- No protection against brute force yet (rate limiting, #124, open)
- No push when the app is closed; it catches up on open
- Android limits background location; a share updates only while the app is open
- A revoked member's phone keeps its old cache until it reconnects

**Visual:** two columns, "What we promise" and "What we do not promise", taken from SRS Section 13.1.

**Speaker notes:** We prefer to state limits rather than overclaim. Live updates run in one server process; that is enough for a family app at demo scale, and the code already hides it behind one interface so a shared message bus can replace it. Login has no rate limit yet, which we would add before any public release. When the app is closed, nothing is pushed; it fetches what changed when it opens. Background location depends on the Android version and the battery saver, so we only promise foreground sharing with sessions that expire on the server. While the app is open, a share sends a fresh location every thirty seconds *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) -->; once the app goes to the background nothing is sent, so two minutes later the receiver sees "last seen", never "live". If repeated foreground updates are not on `main` by the defense, say instead: "a share sends one location when it starts, so after two minutes the receiver sees last seen". My colleague covers the operating-system limits in detail.

---

## Slide 6. Future work

- Rate limiting before any public release
- Live updates across several servers (shared bus)
- Push notifications when the app is closed
- Finish photo messages in chat <!-- PENDING: private photo storage (Tuấn Anh, #32); chat photo messages (Văn Bảo, #42) -->
- Background sharing (F24) after a policy study, and an adaptive interval (F29) <!-- PENDING: F24 background service stays future work (not scheduled, no PR); F29 adaptive policy W3-T7 (Tuấn Anh) / W3-H7 (Huy), research #98-#102, no PR. If foreground updates every 30 s (Huy, #21) are not on `main` by the defense, put "Periodic foreground updates (F07)" back first -->

**Visual:** a short roadmap arrow with the five items in this order, grouped as "before release" (first item) and "next version" (the rest).

**Speaker notes:** The order follows risk. Rate limiting comes first because it protects accounts. Scaling live updates and push notifications improve the experience but do not change the security model, because the phone always fetches data through the same checked API. Location snapshots in chat are built, and the button that sends one from the chat is not on `main` yet <!-- PENDING: location snapshot button in chat (Tuấn Anh, #42) -->. Photo messages are planned on the same private photo storage that Moments uses: a photo can only be sent by the member who uploaded it to that family, and only people in that conversation can download it. They ship once that work is reviewed and merged <!-- PENDING: private photo storage (Tuấn Anh, #32); chat photo messages (Văn Bảo, #42) -->. Periodic updates while the app is open are not on `main` yet <!-- PENDING: repeated foreground location updates (Huy, #21) -->; changing the interval with speed and battery (F29) comes next. Background sharing is last because it needs a study of Android foreground-service rules and Google Play policy, and consent rules if children use the app.
