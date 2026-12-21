# Slides: Testing, Results, Limits and Future Work

> Content for W5-B4 (issue #67). Author: Văn Bảo. Source chapters: `docs/report/testing-and-results.md` and `docs/report/limits-and-future-work.md` (W5-B2). Refreshed against `main` (`56e2649d`) on 22 Dec 2026.
> Placeholders `TBD (W4-B2 / W5-B1 device run)` are filled from the real-device runs. Automated counts come from the final `main` run in the testing chapter (Section 3.1), which Văn Bảo is updating separately; the 30 Nov counts of the first draft are dropped because they came from an integration branch, not `main`. `<!-- PENDING: … -->` names the device run, release-day run or other member's part a line still waits for.

## Where this part sits in the defense

- It follows the live demo (SRS Section 14, steps 1–10). Step 10 (an account from another family is rejected) leads straight into slide 2. <!-- PENDING: final deck order once Huy (W5-H3), Ngọc Anh (W5-N2) and Tuấn Anh (W5-T4) deliver their parts of the deck -->
- Section 14 sets no time budget per part. Proposed: about **5 minutes** for these 6 slides (about 50 seconds each). The rehearsal plan (`docs/defense/rehearsal-plan.md`) times this block and the team confirms or changes the split there.
- Questions L1, L2, O1, S1, X1 and X3 of Section 15 are answered from slides 5, 2 and 6; keep those slides one click away during the Q&A.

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
- A test failing 20 runs in 50 was a real upload bug
- Fixed in the server: 0 failures in 50 runs

**Visual:** left, a sequence diagram of two identical sends meeting at the unique index; right, a before/after bar: 20/50 failed runs before, 0/50 after (#249).

**Speaker notes:** Mobile networks drop requests, so the app retries. Every create command carries a key chosen by the client, and the database refuses a second row with the same key. Our tests fire identical requests at the same moment and count the rows. Writing these tests found a real defect: under a race, location sharing answered 500 instead of returning the existing share. The second story is a flaky test. It failed in twenty of fifty runs. Instead of retrying it, we found the cause: the server closed the connection while a large upload was still in progress, so the phone would see a network reset instead of a clear error. We fixed the server, not the test. Two more flaky tests turned out to be real bugs too: two clocks disagreeing in the sync code, and two threads racing to close the app's WebSocket.

---

## Slide 4. Results

- Automated: TBD unit, integration and end-to-end API tests and TBD Android tests, all passing (final `main` run) <!-- PENDING: final main counts in testing-and-results.md 3.1 (Văn Bảo, #66) -->
- Every pull request checked for breaking API changes (`oasdiff`, #278) and against recorded responses decoded by the app (golden contracts, #281)
- Real devices: TBD of 15 scenarios passed (W4-B2 / W5-B1 device run) <!-- PENDING: T01–T15 on real devices (Văn Bảo, #61, #64) -->
- Devices: TBD (W4-B2 / W5-B1 device run)
- Failures found and fixed: TBD (W4-B2 / W5-B1 device run)

**Visual:** a 15-cell grid T01–T15, each cell green, amber or red, with the two device names and Android versions underneath.

| T01 | T02 | T03 | T04 | T05 | T06 | T07 | T08 | T09 | T10 | T11 | T12 | T13 | T14 | T15 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD | TBD |

**Speaker notes:** These are the numbers from the final run on the production server with version 1.0.0. [Read the counts.] All of these run on every pull request: the API is compared with the base branch, and the app decodes recorded server responses with its own data classes. On real phones we ran the fifteen mandatory scenarios from the test plan. [Say how many passed, name any failure and its fix.] We do not claim a latency figure here; the measured capture-to-display times are in the pervasive computing part.

---

## Slide 5. Honest limits

- One server instance holds all live connections
- Rate limits on login, register and invites; not yet on refresh or chat send
- No push when the app is closed; it catches up on open
- Android limits background location; a share updates only while the app is open
- A revoked member's phone keeps its old cache until it reconnects

**Visual:** two columns, "What we promise" and "What we do not promise", taken from SRS Section 13.1.

**Speaker notes:** We prefer to state limits rather than overclaim. Live updates run in one server process; that is enough for a family app at demo scale, and the code already hides it behind one interface so a shared message bus can replace it. Login, register and invites are rate limited; refresh and chat send are not yet, and the counters live in that one process. When the app is closed, nothing is pushed; it fetches again when it opens. Background location depends on the Android version and the battery saver, so the release build only promises foreground sharing with sessions that expire on the server. While the app is open, a share sends a fresh location every fifteen to ninety seconds, depending on speed, battery and accuracy; once the app goes to the background nothing is sent, so two minutes later the receiver sees "last seen", never "live". A background proof of concept exists in debug builds only. My colleague covers the operating-system limits in detail.

---

## Slide 6. Future work

- A strong `JWT_SECRET` check and rate limits on refresh and chat send, before any public release
- Live updates across several servers (shared bus)
- Push notifications when the app is closed
- Measure the adaptive interval (F29) on real phones <!-- PENDING: F29 measurement on real devices (Huy, Tuấn Anh, #102) -->
- Background sharing (F24) after real-device evidence and a policy study <!-- PENDING: background sharing PoC on real devices (Huy, Tuấn Anh, #259) -->

**Visual:** a short roadmap arrow with the five items in this order, grouped as "before release" (first item) and "next version" (the rest).

**Speaker notes:** The order follows risk. The first item protects accounts: today the API only checks that `JWT_SECRET` is set, not that it is long enough, and refresh and chat send have no rate limit. Scaling live updates and push notifications improve the experience but do not change the security model, because the phone always fetches data through the same checked API. The adaptive interval is built: it changes with speed, battery and accuracy, and the Context screen shows it; what is missing is a measurement on real phones of how many sends it saves. Background sharing is last because it needs real-device evidence, a study of Android foreground-service rules and Google Play policy, and consent rules if children use the app.
