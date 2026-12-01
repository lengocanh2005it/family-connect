# Defense rehearsal plan (W5-B6)

- **Task:** W5-B6 (issue #69), run by Văn Bảo. Rehearsal tasks for everyone: W5-H5, W5-N6, W5-T6.
- **When:** Thu 24/12/2026, the "one full rehearsal with defense questions" of the week 5 plan (`docs/srs/10-work-plan.md`). A second, shorter run on Fri 25/12 only re-asks the questions that scored low.
- **Sources:** demo steps from [Section 14](../srs/14-demo-and-defense.md) and their timing from the video script [`docs/demo/video-script.md`](../demo/video-script.md) (#115); questions from [Section 15](../srs/14-demo-and-defense.md#15-defense-questions-and-answers) (#154); slide content for testing and limits from `docs/report/slides-testing-limits.md` (#148).
- **Goal (acceptance criterion of #69):** every member answers questions about a module they did not write, out loud, on time, without overclaiming.

`<!-- PENDING: … -->` names the work a step still waits for and who owns it; the fallback in the video script applies until it lands. *(not on `main` yet)* means the work is not merged (API or Android): the step works only once it is merged and deployed; the `PENDING` marker after it names the owner and issue.

## 1. Before the rehearsal (owner: Văn Bảo, the day before)

- [ ] Two phones with the build that will be demoed, signed in with the demo accounts from the seed (`docs/testing/demo-seed.md`, #153). Synthetic data only.
- [ ] Phone C or a laptop terminal signed in as the outsider for demo step 10.
- [ ] The deck as it stands, on the presentation laptop.
- [ ] Section 15 printed or open on a second screen **for the asker only**. Answerers have no notes.
- [ ] One copy of the scoring sheet (Section 5) per member, and the follow-up list (Section 6) open in a shared doc.
- [ ] A visible timer. Roles: **timekeeper** (Tuấn Anh), **scorer** (whoever is not answering), **asker** (Văn Bảo; Ngọc Anh asks when Văn Bảo answers).

## 2. Agenda (60 minutes)

| Time | Block | Minutes | Lead | Output |
|---|---|---|---|---|
| 0:00 | Setup and rules: roles, timer, scoring scale | 5 | Văn Bảo | Everyone knows the scale |
| 0:05 | Demo run-through (Section 3) | 10 | Huy drives the phones | Actual time per step, failures noted |
| 0:15 | Slide run, full deck, no stops | 15 | Each part's author | Actual time per part |
| 0:30 | Q&A rotation, 4 rounds (Section 4) | 20 | Văn Bảo asks | A score per answer |
| 0:50 | Debrief: lowest scores, demo and slide overruns | 7 | Văn Bảo | Follow-up list filled |
| 0:57 | Assign follow-ups and the Friday re-ask | 3 | Văn Bảo | Owner and due date per item |

Hard stop at 1:00. Anything not covered goes to the follow-up list, not into overtime.

## 3. Demo run-through: timing per step

The target lengths are those of the video script (#115), which add up to 7:45. The live demo gets the same budget; the remaining time in the 10-minute block absorbs setup between steps. The timekeeper writes the actual time of each step; a step that runs over by more than 15 s goes to the follow-up list.

| Step (Section 14) | Target | Ends at | Phones | Actual | Fallback if not in the build |
|---|---|---|---|---|---|
| Opening | 0:20 | 0:20 | A, B | | — |
| 1. Onboarding (create family, QR, join) | 0:50 | 1:10 | A, B | | Needs invite claim (API), the family map, create family and the QR invite and scan screens, all *(not on `main` yet)* <!-- PENDING: invite claim and QR invite and scan (Ngọc Anh, #19); create a family and members screen (Ngọc Anh, #18); family map from the locations API (Huy, #22) -->. The scan joins at once, with no confirm screen. If the scanner module is missing, B types the code; if QR invite and scan is not merged, show family creation only. Opening the QR with the system camera is *(not on `main` yet)* <!-- PENDING: invite landing page and assetlinks.json (Ngọc Anh, #19); invite App Link (Ngọc Anh, #19); QR invite and scan (Ngọc Anh, #19) -->: it opens the Join screen with the code prefilled and B still taps Join; use the in-app scanner unless the landing page and App Link are merged and App Link verification was checked on the build. |
| 2. Location (share 30 min, marker with time and accuracy) | 0:45 | 1:55 | A, B | | Needs the family map, create family and start/stop sharing (and recipients), all *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21); share recipients (Huy, #23); family map from the locations API (Huy, #22); create a family and members screen (Ngọc Anh, #18) -->. Grant location from the map's button first: the share screen does not ask. The share sends one fix at start, then a new fix every 30 s while A's app stays in the foreground *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21); share recipients (Huy, #23) -->; without them it sends one fix only. Keep A's app on screen. |
| 3. Context (moving marker, interval grows) | 0:50 | 2:45 | A, B | | Context screen *(not on `main` yet)* <!-- PENDING: Context screen (Tuấn Anh, #48); family map from the locations API (Huy, #22) -->; its interval is a fixed 30 s. With repeated foreground updates *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21); share recipients (Huy, #23) --> A's marker moves on B's map about every 30 s while A's app is open (B's map refreshes every 30 s, so allow up to a minute); the interval never grows. Use the fallback narration of the video script; never say "sends less often" or "in the background". Without repeated updates, show the Context screen only and drop the "every thirty seconds" sentence. <!-- PENDING: adaptive UpdatePolicy F29 / W3-T7 (Tuấn Anh), W3-H7 (Huy), #98-#102, no PR --> <!-- PENDING: background sharing F24 stays future work (skeleton closed); device check of repeated foreground updates on the demo build (Huy, #21) --> |
| 4. Control (stop sharing) | 0:30 | 3:15 | A, B | | Stop bar on the map *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21) -->. B opens the Family sheet to refresh (no pull-to-refresh on the family map). |
| 5. Check-in | 0:30 | 3:45 | A, B | | Needs the places and check-in API and screens *(not on `main` yet)* <!-- PENDING: saved places (Tuấn Anh, #44); check-in and timeline (Tuấn Anh, #45) -->. Create the shared place beforehand (typed coordinates). If not merged, drop the step and give its time to step 8. |
| 6. Moments (photo, place, reaction, comment) | 0:45 | 4:30 | A, B | | Needs media storage, moments, comments and reactions (API and Android) *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32); moments and comments (Tuấn Anh, Huy, Ngọc Anh, #33 #34 #35); reactions (Huy, Ngọc Anh, #36) -->. The place is typed. Without reactions, skip the reaction. |
| 7. Chat (group message, location snapshot) | 0:40 | 5:10 | A, B | | Snapshot button *(not on `main` yet)* <!-- PENDING: location snapshot button in chat (Tuấn Anh, #42); chat photo messages, Android (Văn Bảo, #42) -->; text only if it is not merged. |
| 8. Failure (offline, stale marker, no duplicate) | 1:00 | 6:10 | A, B | | Needs the Room cache, chat outbox and offline banner *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38); chat outbox (Huy, #39); offline banner and delivery chips (Huy, #41) --> and the Context screen for the network row <!-- PENDING: Context screen (Tuấn Anh, #48) -->. Without the outbox: failed message retried with the same key; one copy on B. With repeated foreground updates, A's uploads fail in airplane mode (latest wins, nothing queued, back-off to 90 s) and B's marker turns stale two minutes after the last upload that arrived; keep A's app in the foreground. Without them the marker is stale two minutes after the share starts, offline or not. |
| 9. Permission (revoke GPS, no crash) | 0:35 | 6:45 | A | | Banner and auto-resume *(not on `main` yet)* <!-- PENDING: location permission recovery (Huy, #50); family map from the locations API (Huy, #22) -->. A revoke or Location off also stops an active share and shows a toast; it is never resumed *(not on `main` yet)* <!-- PENDING: share reconcile and stop on location loss (Huy, #50); share recipients (Huy, #23) -->, so B sees "Sharing off". Without the stop-on-revoke work, run it with no share active: the share would only go stale and end at expiry. |
| 10. Security (outsider gets `404`, member gets `200`) | 0:40 | 7:25 | laptop | | — (on `main`) |
| Closing | 0:20 | 7:45 | A, B | | — |

## 4. Q&A rotation

**Rule:** each member answers **4 questions** from Section 15 about modules they did not write (N = 4). An answer is at most 60 s, said aloud, without notes. If it scores 4 or less (Section 5), the question's owner gives the reference answer in at most 30 s. Then the next question.

Owners, from the "Answer" field of Section 15: Văn Bảo (A1, A4, A5, S3, C1–C7, O2, T1–T4, X3), Ngọc Anh (S1, S2, S4, S5, U1–U6, X1), Tuấn Anh (A2, A3, L1–L5, X2), Huy (L6, O1, O3, O4). Draft questions in 15.9.1 and 15.9.2 are not used until their owners confirm them.

| Round | Văn Bảo answers | Ngọc Anh answers | Tuấn Anh answers | Huy answers |
|---|---|---|---|---|
| 1 | U1 (refresh race) | C2 (ids-only hints) | C1 (one message per retry) | S2 (`404`, not `403`) |
| 2 | L3 (live or stale) | O4 (removed while offline) | U2 (JWT after logout) | C3 (removed while connected) |
| 3 | O1 (stop while offline) | L5 (who sees my location) | O3 (message written offline) | L4 (wrong "arrived") |
| 4 | S4 (weakest point of `FamilyAccessPolicy`) | A2 (why pervasive computing) | T3 (trusting AI-written code) | X3 (what to fix first) |
| Spare | L1, U4 | C5, L1 | X1, S5 | A4, C6 |

Every member answers about all three other members' modules at least once. Use a spare only if a round finishes early or a question has just been asked in the slide run.

**Order:** round 1 for all four members, then round 2, and so on, so nobody answers twice in a row. About 16 answers × (60 s + 15 s scoring) = 20 minutes.

## 5. Scoring sheet

One row per answer. Each criterion scores 0 (no), 1 (partly) or 2 (yes); maximum 8.

| Criterion | 2 means |
|---|---|
| **Correct** | Matches the Section 15 answer; no wrong fact |
| **Mechanism** | Names how it works (the constraint, the check, the test), not only that it works |
| **Honest** | States limits and unbuilt parts (`PENDING`) instead of overclaiming |
| **On time** | Said in 60 s or less, without notes |

| Round | Member | Question | Correct | Mechanism | Honest | On time | Total /8 | Note for follow-up |
|---|---|---|---|---|---|---|---|---|
| 1 | Văn Bảo | U1 | | | | | | |
| 1 | Ngọc Anh | C2 | | | | | | |
| 1 | Tuấn Anh | C1 | | | | | | |
| 1 | Huy | S2 | | | | | | |
| 2 | Văn Bảo | L3 | | | | | | |
| 2 | Ngọc Anh | O4 | | | | | | |
| 2 | Tuấn Anh | U2 | | | | | | |
| 2 | Huy | C3 | | | | | | |
| 3 | Văn Bảo | O1 | | | | | | |
| 3 | Ngọc Anh | L5 | | | | | | |
| 3 | Tuấn Anh | O3 | | | | | | |
| 3 | Huy | L4 | | | | | | |
| 4 | Văn Bảo | S4 | | | | | | |
| 4 | Ngọc Anh | A2 | | | | | | |
| 4 | Tuấn Anh | T3 | | | | | | |
| 4 | Huy | X3 | | | | | | |

Pass mark: 6/8. Every answer under 6 goes to the follow-up list and is re-asked on Friday.

## 6. Follow-up list

Filled during the debrief. Every item has one owner and a due date before submission (Fri 25/12).

| # | Kind (answer, demo, slide) | What went wrong | Action | Owner | Due | Done |
|---|---|---|---|---|---|---|
| 1 | | | | | | |
| 2 | | | | | | |
| 3 | | | | | | |

Kinds of action: rewrite the Section 15 answer (it was wrong or unclear), re-practise (the answer is right but was not known), fix a demo step or move it to the fallback, cut or reorder a slide.

## 7. Flashcards: Văn Bảo's questions

One line each, to say first; the full answer is in Section 15.

| ID | Question | One-line answer |
|---|---|---|
| A1 | How is the backend organised? | Four layers per module, dependencies inward, enforced by `eslint-plugin-boundaries`; modules talk only through application ports; authorization lives in the use case. |
| A4 | Why in-memory WebSocket rooms, no Redis? | One API instance in the MVP; the hub sits behind `HintPublisher`, so a shared bus can replace it without touching the publishers. |
| A5 | How do the app and the API stay compatible? | Swagger is the contract: `oasdiff` on every PR, golden responses decoded by the Kotlin DTOs, `release:check` against the previous release. |
| S3 | How do you know the security tests test something? | A member control that must not get `404`, every rule broken once on purpose until red, and a route registry that fails CI on an unlisted route. |
| C1 | Two identical sends at once: why one row? | `UNIQUE(sender_id, client_message_id)` + `INSERT … ON CONFLICT DO NOTHING` + read: the loser reads the winner's row; another body gives `409`. |
| C2 | Why ids only on the WebSocket? | One read path, one authorization check: REST is the source of truth, so a lost or duplicate hint is harmless; `toWireHint` allows only UUIDs. |
| C3 | Removed or logged out while connected? | Next REST call is `404`; eviction drops their sockets from the family and its conversation rooms; logout closes with `4001`; tokens expire in 15 min. The revocation flow that stops shares, sets `left_at` and evicts after commit is not on `main` yet <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->. |
| C4 | What does an offline or killed app miss? | Hints, never data: no push, but it reconnects and refetches on every resume and the chat catches up from its sync cursor. |
| C5 | Can a client edit its sync cursor? | No: HMAC-signed and bound to one stream (`400 SYNC_CURSOR_INVALID`), and membership is checked before the cursor is read. |
| C6 | How could sync miss a message? | Two clocks: rows stamped by the API clock, cursors by the database clock. Triggers now stamp with `clock_timestamp()`; an integration test proves it. |
| C7 | Chat location vs live sharing? | A snapshot: validated once, no update method, a changed resend gets `409`, no share and no tracking (T09). |
| O2 | How do retries avoid duplicates? | A client key under a unique constraint per create (`requestId`, `commandId`, `clientSampleId`, `clientMessageId`); same key, other body is `409`. |
| T1 | How do you test the system? | Unit with fakes and a fixed clock, integration and e2e on real PostgreSQL reset before each test, contract checks, T01–T15 on two phones. |
| T2 | Did tests find real bugs? | Four timing bugs: share race `500`, oversized upload reset, sync clock mismatch, Android `4001` race; each fixed in the code, not the test. |
| T3 | How do you trust AI-written code? | CI is the judge, security code is read line by line by a second person, every security test is broken once, every author explains their PR. |
| T4 | Can the app still read the API? | `oasdiff` per PR, golden responses recorded by the API and decoded by the production Kotlin DTOs, `release:check` on release day. |
| X3 | What would you fix first? | Rate limiting (#124), then multi-server hints, push, finishing photo messages (#42), and background sharing last; the weak `JWT_SECRET` is already refused. |
| — | Mid-handshake logout gap? | A logout between the session check and the socket registration leaves that socket open until its token expires, at most 15 minutes, with id-only hints. |
| — | Revoked member's share? | On `main`, a known gap pinned by an `it.failing` test. The planned revocation flow <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) --> stops the member's shares in the same transaction; an upload to the old share id then gets `410 SHARE_REVOKED`. The members screen calls it (Leave, Remove, Make owner) and drops that family's local data *(not on `main` yet)* <!-- PENDING: members screen: leave, transfer, remove (Ngọc Anh, #30); create a family and members screen (Ngọc Anh, #18) -->. |
| — | Who gets an inbox row when someone joins? | Every other active member, once, inside the claim transaction; the entity is the membership, so a replay or a rejoin of the same family adds nothing *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) -->. |
