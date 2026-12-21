# Defense rehearsal plan (W5-B6)

- **Task:** W5-B6 (issue #69), run by Văn Bảo. Rehearsal tasks for everyone: W5-H5, W5-N6, W5-T6.
- **When:** Thu 24/12/2026, the "one full rehearsal with defense questions" of the week 5 plan (`docs/srs/10-work-plan.md`). A second, shorter run on Fri 25/12 only re-asks the questions that scored low.
- **Sources:** demo steps from [Section 14](../srs/14-demo-and-defense.md) and their timing from the video script [`docs/demo/video-script.md`](../demo/video-script.md); questions from [Section 15](../srs/14-demo-and-defense.md#15-defense-questions-and-answers); slide content for testing and limits from `docs/report/slides-testing-limits.md`. All three were refreshed on `main` on 22 Dec (#368).
- **Goal (acceptance criterion of #69):** every member answers questions about a module they did not write, out loud, on time, without overclaiming.

Status on 22 Dec 2026: every demo step's feature is on `main`. All ten steps passed on two emulators (T01–T15, `docs/srs/12-test-plan.md` §12.4.2). `<!-- PENDING: … -->` names what is still not built, and who owns it.

## 1. Before the rehearsal (owner: Văn Bảo, the day before)

- [ ] Two phones with the build that will be demoed (`v1.0.0` once #62 tags it, `v1.0.0-rc1` until then), signed in with synthetic demo accounts as in `docs/testing/device-run-runbook.md`. Synthetic data only.
- [ ] A shared Saved Place prepared at public coordinates, so step 5 does not need typing on stage.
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

| Step (Section 14) | Target | Ends at | Phones | Actual | Watch for |
|---|---|---|---|---|---|
| Opening | 0:20 | 0:20 | A, B | | Placeholder text on the sign-in screen until #369 is fixed: start signed in. |
| 1. Onboarding (create family, QR, join) | 0:50 | 1:10 | A, B | | The scan only previews: B still taps **Join family**. If the scanner fails, B types the code; lowercase and missing dashes are accepted. A taps **Refresh** to show B as Member. |
| 2. Location (share 30 min, marker with time and accuracy) | 0:45 | 1:55 | A, B | | Grant location from the map first. Keep A's app on screen: updates pause when it is closed. |
| 3. Context (moving marker, interval) | 0:50 | 2:45 | A, B | | The interval adapts in the foreground: 15 s moving, 30 s by default, 90 s when stationary (`AdaptiveUpdatePolicy`). Never say "in the background": background sharing is a debug-only PoC <!-- PENDING: background sharing PoC (Huy, Tuấn Anh, #259); F29 measurements (#98–#102) -->. |
| 4. Control (stop sharing) | 0:30 | 3:15 | A, B | | Stop needs no confirm. B's map drops A from "live" at its next refresh (about 15 s). |
| 5. Check-in | 0:30 | 3:45 | A, B | | `VERIFIED` only inside the place's radius with accuracy ≤ 100 m; indoors it will likely be `UNVERIFIED`, which is the honest answer. |
| 6. Moments (photo, place, reaction, comment) | 0:45 | 4:30 | A, B | | The photo comes from the camera, the place from "Add location". A fresh comment may read "In 0 minutes" until #369 is fixed. |
| 7. Chat (group message, location snapshot) | 0:40 | 5:10 | A, B | | The location button sends a snapshot; B opens it on a map. No share is started. |
| 8. Failure (offline, stale marker, no duplicate) | 1:00 | 6:10 | A, B | | B shows "Last seen" about 2 minutes after A's last upload, so start step 8 early or narrate the wait. The queued message shows "Waiting to send" and arrives once, a few seconds after reconnect. |
| 9. Permission (revoke GPS, no crash) | 0:35 | 6:45 | A | | Revoking restarts the app (Android behaviour); chat and feed keep working, and "Get location" explains before asking again. |
| 10. Security (outsider gets `404`, member gets `200`) | 0:40 | 7:25 | laptop | | — |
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
| A5 | How do the app and the API stay compatible? | Swagger is the contract: `oasdiff breaking` on every PR, golden responses decoded by the production Kotlin DTOs, and `426 APP_UPDATE_REQUIRED` for builds that are too old. |
| S3 | How do you know the security tests test something? | A member control that must not get `404`, every rule broken once on purpose until red, and a route registry that fails CI on an unlisted route. |
| C1 | Two identical sends at once: why one row? | `UNIQUE(sender_id, client_message_id)` + `INSERT … ON CONFLICT DO NOTHING` + read: the loser reads the winner's row; another body gives `409`. |
| C2 | Why ids only on the WebSocket? | One read path, one authorization check: REST is the source of truth, so a lost or duplicate hint is harmless; `toWireHint` allows only UUIDs. |
| C3 | Removed or logged out while connected? | Next REST call is `404`; removal revokes shares, recipients and conversations in one transaction; the hub re-checks access before every hint, then eviction drops the sockets; logout closes with `4001` at once. |
| C4 | What does an offline or killed app miss? | Hints, never data: no push, but it reconnects on resume, gets `ready` and refetches the latest page over REST; the app does not use the `/changes` cursor routes yet. |
| C5 | Can a client edit its sync cursor? | It can, and it gains nothing: the cursor is a position, not a permission, unsigned on purpose; membership is checked first and the query reads only that stream (`400 SYNC_CURSOR_INVALID` for another stream). |
| C6 | How could sync miss a message? | Two clocks: rows were stamped by the API clock, cursors by the database clock. Triggers now stamp `updated_at` with `clock_timestamp()`, and the cursor stays 5 s behind the database clock. |
| C7 | Chat location vs live sharing? | A snapshot: validated once, no update method, a changed resend gets `409`, no share and no tracking (T09). |
| O2 | How do retries avoid duplicates? | A client key under a unique constraint per create (`requestId`, `commandId`, `clientSampleId`, `clientMessageId`); same key, other body is `409`. |
| T1 | How do you test the system? | Unit with fakes and a fixed clock, integration and e2e on real PostgreSQL reset before each test, contract checks, T01–T15 on two phones. |
| T2 | Did tests find real bugs? | Four timing bugs: share race `500` (#279), oversized upload reset (20/50 → 0/50, #249), sync clock mismatch, Android `4001` race (#302); each fixed in the code, not the test. |
| T3 | How do you trust AI-written code? | CI is the judge, security code is read line by line by a second person, every security test is broken once, every author explains their PR. |
| T4 | Can the app still read the API? | `oasdiff` per PR, and golden responses recorded by the API and decoded by the production Kotlin DTOs (#281); a release-day diff against the previous tag is run by hand (`rc1` → `main`: no changes). |
| X3 | What would you fix first? | A minimum strength check for `JWT_SECRET` (today it only must be set), then rate limits on refresh and chat with a shared store, multi-server hints, push, and background sharing last. |
| — | Mid-handshake logout gap? | Closed: the gateway checks the token again after the socket registers, so a logout in between closes it with `4001`. |
| — | Revoked member's share? | Leave and remove stop the member's shares in the same transaction (#289); an upload to the old share id then gets `404`, and B's map shows no marker. |
| — | Who gets an inbox row when someone joins? | Every other active member, once, inside the claim transaction; a rejoin is a new membership, so it is announced again. |
