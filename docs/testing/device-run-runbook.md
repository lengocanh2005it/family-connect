# Device run runbook: flows A–E and T01–T15

Step-by-step script for running the end-to-end flows ([05-e2e-flows.md](../srs/05-e2e-flows.md)) and the mandatory tests T01–T15 ([12-test-plan.md §12.1](../srs/12-test-plan.md#121-mandatory-end-to-end-demos)) on two real phones.

- W4-B2 (#61): first run, on staging.
- W5-B1 (#64): second run, on the `v1.0.0` release APK and the production server.
- The demo recording (#68) can reuse the same preparation and accounts.

A step marked **(needs #N)** depends on a feature that was not on `main` when this runbook was written. If that issue is still open on the day of the run, mark the test `blocked` and name the issue. Do not try to work around it.

### Status of the needed issues (1 Dec 2026)

Checked against `main`, the open pull requests and the issue tracker. *In review* means the code exists in an open PR with green CI (all of Văn Bảo's PRs also pass together on the integration branch #161). *Draft* means the code exists in a draft PR that its owner may still change or close. Either one is usable on the day of the run only once merged and deployed. `<!-- PENDING: … -->` names what is not drafted yet and who owns it. Re-check this table the day before each run.

| Issue | Feature | Status on 1 Dec | Runnable once the drafts merge | Used by |
|---|---|---|---|---|
| #16 | Register in the app | In review (#119) | — | T01 |
| #18 | Create a family in the app | Screen on `main`; not wired to the API <!-- PENDING: create-family screen wired to POST /v1/families (#18, Ngọc Anh), not drafted --> | Until it is wired, create the family from the laptop (`POST /v1/families`) | T01, Flow A |
| #19 | QR invite and join | Invite creation API on `main`. Claim `POST /v1/invites/claim` and Owner revoke: draft #168 → #169 → #170 (Ngọc Anh). Join by typed code: draft #172 (Ngọc Anh). QR scan not drafted <!-- PENDING: QR scan with play-services-code-scanner (W2-N3, Ngọc Anh), not drafted --> | T01 steps 4–6 and Flow A steps 2–3 by **typing** the code (#168 + #169 + #172); revoke check from the laptop (#170) | T01, Flow A |
| #21 | Start and stop sharing from the app | API on `main`; the share screen uses local data <!-- PENDING: share screen wired to POST /v1/shares and stop (#21, W2-H2, Huy), not drafted --> | Until it is wired, start and stop shares from the laptop (`POST /v1/shares`, `POST /v1/shares/:id/stop`) | T02, T03, T11, T15, Flow B |
| #22 | Map reads `/locations` | Draft #164 (Huy): reads `GET /v1/families/{id}/locations` every 30 s while visible and when the Family sheet opens; badge from the server's `freshness`; `accuracyLow` from the server; no pull-to-refresh | Phone B's side of T02 step 3, T03 step 2, T14 step 2, T15 steps 4–5 and Flow E steps 1–3 (#164) | T02, T14, Flow B, Flow E |
| #23 | Choose recipients | API on `main` (`recipients`); app not built <!-- PENDING: recipient picker W2-H3 (#23, Huy), not drafted --> | — | T02 step 5 |
| #27 | Group chat | API in review (#78-#123, #142); app in review (#130-#143) | — | T04, T06, T09, T13, Flow D |
| #28 | Realtime hints | API in review (#120-#128, #142); app in review (#135-#137, #143) | — | Flow A step 1 (optional) |
| #30 | Remove a member | API: leave, transfer ownership and remove member with revocation in one transaction, draft #171 (Ngọc Anh, stacked on #166). App screen not drafted <!-- PENDING: Android remove-member screen (#30, Ngọc Anh), not drafted --> | T10 steps 1–2 from the laptop (`DELETE /v1/families/:id/members/:userId`, #171) | T10, Flow D step 2 |
| #32-#36 | Photo storage, moments, feed, comments, reactions | API: media draft #165; post, feed, edit, delete and comments draft #176 → #177 → #178 (all Tuấn Anh). Reactions not drafted. Screens not drafted <!-- PENDING: Create Moment W2-H4 (Huy), Feed W2-T7 (Tuấn Anh), comments sheet W3-N8 (Ngọc Anh), reactions #36 (W3-H6, Huy), not drafted --> | T08 step 4 (outsider and no-token checks) from the laptop (#165 + #176 + #177) | T04 step 4, T08, Flow C |
| #38-#41 | Room cache, outbox, drafts, offline UI | Not built <!-- PENDING: Room cache #38, outbox #39, drafts #40, offline UI #41 (Huy), not drafted --> | — | T05, T06, Flow B step 4, Flow D |
| #42 | Location in chat | API in review (#150); app shows the bubble (#162); the send button and map preview (W3-T5) are not built <!-- PENDING: snapshot send button and map preview W3-T5 (Tuấn Anh), not drafted -->. Photo in chat: draft #166 (API) and #167 (app), Văn Bảo, need #165 | T09 with the laptop fallback below | T09 |
| #44, #45 | Saved places, check-in | API: places draft #173, check-in draft #174, timeline draft #175 (Tuấn Anh, stacked on #142). Screens not drafted <!-- PENDING: Saved places W3-T3 and Check-in W3-T4 screens (Tuấn Anh), not drafted --> | T07 from the laptop (#173 + #174 + #175), see the fallback in T07 | T07 |
| #50 | Permission revoke recovery | Not built <!-- PENDING: permission revoke recovery #50 (W3-H4, Huy), not drafted --> | — | T04 |
| — | Demo seed (`seed:demo`, [demo-seed.md](demo-seed.md)) | In review (#153); it creates accounts, families and a share, not chat or notifications | — | Section 1.2 |
| — | Server-side share expiry | On `main` (#97) | — | T15, Flow E |

A step run from the laptop instead of the phone counts as `pass` only for its server-side check; write "API only, screen not built" in Notes.

## 1. Preparation (about 20 minutes)

### 1.1 Devices and build

| | Phone A | Phone B |
|---|---|---|
| Signed in as | Owner A | Member A |
| Role in §12.1 | "A": shares, posts, goes offline | "B": views, comments, gets removed |
| Needs | Location on, can toggle Wi-Fi and mobile data | Camera (to scan the QR) |

1. Install the same build on both phones: the debug APK built from `main` for #61, the release APK `v1.0.0` for #64. Write down its `versionName` and the commit or tag.
2. Point both phones at the server: staging for #61 (`API_BASE_URL` of the build), production for #64.
3. Check that the API answers: open `<api>/health` in the phone browser. You should see `{"status":"ok"}`.
4. Turn off battery optimisation for the app on phone A, so the OS does not stop it in the middle of a test. Undo this for T15.
5. Set both phones to automatic time. Freshness is computed against the server clock.

### 1.2 Accounts and data

On staging, run the demo seed from your laptop ([demo-seed.md](demo-seed.md)):

```bash
cd api && SEED_DEMO=1 DATABASE_URL=<staging, through an ssh tunnel> bun run seed:demo
```

Copy the printed table into your own notes, not into the repo, an issue or an AI agent. You get:

| Account | Use |
|---|---|
| Owner A | Phone A |
| Member A | Phone B |
| Member A2 | Second member for recipient checks (T02) and removal (T10) |
| Outsider B | Family B. Used for every "another family" check (T08, T12) |

The seed also leaves one active share by Owner A around "Demo Park", a fictional place. Its newest point is `FRESH` for 2 minutes, then `STALE`. Use it for Flow E and T14, which then need no waiting.

For #64 on production: the seed refuses to run there. Register the four accounts in the app with `@demo.familyconnect.test` emails and generated passwords, then build Family A and Family B through the app (Flow A).

Rules for every run:

- Use synthetic data only: demo accounts, test photos (a plant, a mug), test captions. Never use a real person's name, face or address.
- To run outdoors, walk around a public place. Never start or check in at a home or school address. For check-in (T07), create a saved place named "Demo School" at a public spot.
- Re-run the seed between full runs to reset accounts, families and the share. It also deletes accounts you registered with the demo email domain.

### 1.3 API helper (laptop)

Some checks are faster with `curl` than with a phone. Tokens expire, so log in again when you get a `401`. Never paste a token or password into an AI agent.

```bash
export API=https://<staging-host>        # no trailing slash
login() {  # usage: login owner-a ; asks for the password without echoing it
  read -rs "pw?password for $1: "; echo
  curl -s "$API/v1/auth/login" -H 'content-type: application/json' \
    -d "{\"email\":\"$1@demo.familyconnect.test\",\"password\":\"$pw\"}" | jq -r .accessToken
}
OWNER=$(login owner-a); MEMBER=$(login member-a); OUTSIDER=$(login outsider-b)
FAMILY_A=<from the seed output>; FAMILY_B=<from the seed output>
call() { curl -s -w '\nHTTP %{http_code}\n' -H "authorization: Bearer $1" "${@:2}"; }
```

(`read -rs "pw?..."` is zsh syntax. In bash use `read -rsp "password for $1: " pw`.)

### 1.4 Evidence

- Folder: one per run, for example `w4-staging/` or `w5-v1.0.0/`, in the team's shared drive. Not in git.
- Screenshot name: `<run>_<ID>_s<step>_<phone>.png`, for example `w4_T03_s4_B.png`. Use the step number from this runbook and the phone letter, or `api` for terminal output.
- Screen recording: `<run>_<ID>_<phone>.mp4`. Record only where a step says so (T05, T06, T15).
- API output: paste the `call ...` output into `<run>_<ID>_api.txt`. Delete the `Bearer` token first.
- Run log: start each run with one line saying date, tester, phone A model and Android version, phone B model and Android version, network (Wi-Fi or mobile), app `versionName`, and server commit or tag.
- Bugs: every `fail` gets an issue labelled P0, P1 or P2 with the screenshot attached. Put the issue number in the result cell.

### 1.5 Suggested order

To avoid redoing setup, run: T12 → T13 → Flow A/T01 → T02 → T14 → T03 → Flow B → T07 → T08 → Flow C → T09 → T04 → T05 → T06 → Flow D step 1 → T11 → Flow E → T15 → T10 with Flow D step 2 (last, because it removes phone B from the family).

Result values are `pass`, `fail` or `blocked`. `blocked` means a feature or device is missing. Name the issue.

"Refresh the map" on phone B means: open the Family sheet, or wait up to 30 seconds. The map in draft #164 polls every 30 s while it is visible and has no pull-to-refresh gesture.

---

## 2. Tests T01–T15

### T01: Owner A creates a family, B joins through the QR

**Needs:** #18 (create family in the app), #19 (claim: draft #168–#170; join by typed code: draft #172; QR scan not drafted), #16 (register in the app). Until QR scan exists, do steps 4–6 by typing the code on New connection → Join with a code; the app accepts lowercase, spaces and hyphens.
**Start:** phone A signed in as Owner A. Phone B signed out.

1. Phone B: register a new account `t01-<ddmm>@demo.familyconnect.test`. → Signed in, no family yet.
2. Phone A: Create Family, name it `T01 Family`. → The family shows Owner A as OWNER. Screenshot `s2_A`.
3. Phone A: open the invite QR for `T01 Family`. → QR and expiry time shown. Screenshot `s3_A`.
4. Phone B: scan the QR (or type the code) and join. → Toast "You're in T01 Family", then the map. Phone A's member list shows the new account after a refresh. Screenshots `s4_A`, `s4_B`.
5. Replay: phone B uses the same code again. → Succeeds as "already a member" (`200`), and phone A's list still has one membership for it. Then sign phone B in as Member A2 and use the same code. → "This code is invalid or has expired. Ask the family owner for a new one." (`410 INVITE_UNAVAILABLE`), no new member. Screenshot `s5_B`.
6. Expired code: create an invite, wait until it expires (or use one from an earlier day), then join with it on phone B. → The same "invalid or has expired" message, no new membership. Screenshot `s6_B`.
7. Revoked code (laptop, needs #170): create an invite as Owner A, note its `id`, then `call $OWNER -X DELETE $API/v1/families/$FAMILY_A/invites/<id>`. → `HTTP 204`. Claim it: `call $MEMBER -X POST $API/v1/invites/claim -H 'content-type: application/json' -d '{"token":"<code>"}'` → `HTTP 410`. Save as `T01_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T02: A shares a location, B opens the map

**Needs:** #21 (start sharing from the app), #22 (map reads `/locations`).
**Start:** phone A = Owner A, phone B = Member A, both in Family A, location on for phone A.

1. Phone A: if the app shows the seeded share as active, tap Stop Sharing first.
2. Phone A: Share Location, whole family, 30 minutes. Grant permission if asked. → "Sharing until hh:mm" shown. Screenshot `s2_A`.
3. Phone B: open the map, refresh. → Owner A's marker with "updated X ago" and accuracy. Screenshot `s3_B`.
4. Only permitted data: run `call $OUTSIDER $API/v1/families/$FAMILY_A/locations`. → `HTTP 404`. Save as `T02_api.txt`.
5. Recipients (needs #23): stop, then share with Member A2 only. Phone B refreshes. → No live marker for Owner A on phone B. Screenshot `s5_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T03: A taps Stop Sharing

**Needs:** #21.
**Start:** after T02 (phone A is sharing with the family).

1. Phone A: tap Stop Sharing. → Sharing shown as off at once. Screenshot `s1_A`.
2. Phone B: open the Family sheet (or wait up to 30 s; #164 has no pull-to-refresh). → Owner A shows "Sharing off", with no marker. Screenshot `s2_B`.
3. Server check: `call $MEMBER $API/v1/families/$FAMILY_A/locations`. → Owner A has no position, or is missing from `members`. Save as `T03_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T04: A revokes location permission

**Needs:** #50 (permission revoke recovery). Chat (#27) and Moments (#34) for the last step.
**Start:** phone A is sharing.

1. Phone A: Android Settings → Apps → FamilyConnect → Permissions → Location → Don't allow. Return to the app.
2. Phone A: → No crash. Sharing stops or the app asks for permission again. No new fixes go out. Screenshot `s2_A`.
3. Phone B: refresh after 2 minutes. → Owner A's marker is `STALE` or off, never live. Screenshot `s3_B`.
4. Phone A: send a chat message and open the Moments feed. → Both work. Screenshot `s4_A`.
5. Phone A: give the permission back (Allow only while using the app).

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T05: A loses the network for 5 minutes

**Needs:** #41 (stale and offline UI), #38 (Room cache), #40 (drafts).
**Start:** phone A is sharing. Phone B is on the map. Start a screen recording on phone B (`T05_B.mp4`).

1. Phone A: turn off Wi-Fi and mobile data. Keep location on. Note the time.
2. Phone A: open the chat and the feed. → Cached messages and posts are shown, with an offline banner. Type a draft, leave the screen and come back. → The draft is kept. Screenshot `s2_A`.
3. Phone B: after 2 minutes, refresh. → Owner A shows "updated X min ago" or `STALE`, never live. Screenshot `s3_B`.
4. Wait until 5 minutes have passed. Phone B: refresh. → Still `STALE`, and the age has grown. Screenshot `s4_B`. Stop the recording.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T06: A restores the network

**Needs:** #39 (outbox with WorkManager retry), #27 (chat).
**Start:** directly after T05, phone A still offline. Start a screen recording on phone A (`T06_A.mp4`).

1. Phone A, still without network: send 2 chat messages, `T06 one` and `T06 two`. → Both show as queued. Screenshot `s1_A`.
2. Phone A: turn Wi-Fi or mobile data back on. → Both become sent within about a minute. Stop the recording.
3. Phone B: open the chat. → Each message appears exactly once, in order. Screenshot `s3_B`.
4. Phone A: if sharing is still on, phone B refreshes the map. → Owner A is fresh again.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T07: A checks in manually

**Needs:** #44 (saved places, draft #173), #45 (check-in, draft #174; timeline, draft #175); the screens (W3-T3, W3-T4) are not drafted.
**Start:** phone A has a SHARED saved place "Demo School" at a public spot. A check-in at a PRIVATE place is visible to its creator only and notifies nobody.

**Laptop fallback while the screens are missing** (counts for the server side only):

```bash
PLACE=$(call $OWNER -X POST $API/v1/families/$FAMILY_A/places -H 'content-type: application/json' \
  -d "{\"requestId\":\"$(uuidgen)\",\"name\":\"Demo School\",\"lat\":10.7769,\"lon\":106.7009,\"visibility\":\"SHARED\"}" | head -1 | jq -r .id)
call $OWNER -X POST $API/v1/families/$FAMILY_A/checkins -H 'content-type: application/json' \
  -d "{\"requestId\":\"$(uuidgen)\",\"placeId\":\"$PLACE\",\"type\":\"IN\"}"   # → 201, source MANUAL, verification UNVERIFIED (no fix sent)
call $MEMBER "$API/v1/families/$FAMILY_A/checkins?limit=5"                     # → the IN event with placeName, MANUAL, UNVERIFIED
```

The server says `VERIFIED` only when a `fix` is sent that is within 150 m of the place, accurate to 50 m or better and at most 2 minutes old. A second `IN` at the same place gets `409 ALREADY_CHECKED_IN`; `OUT` without an open `IN` gets `409 NOT_CHECKED_IN`. Save as `T07_api.txt`.

1. Phone A: Check in at "Demo School". → Confirmation. Screenshot `s1_A`.
2. Phone B: open the timeline. → The event shows `MANUAL` and `UNVERIFIED` (or verified if phone A was within the place radius with a good fix). Screenshot `s2_B`.
3. Phone A: Check out. Phone B: refresh. → A check-out event is shown. Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T08: A posts a photo and a place tag, B comments

**Needs:** #32 (photo storage), #33 (post), #34 (feed), #35 (comments).

1. Phone A: new moment, a test photo, caption `T08`, attach the place "Demo Park". Post. → The post is in the feed. Screenshot `s1_A`.
2. Phone B: open the feed. → The same photo, caption and place. Comment `T08 comment`. Screenshot `s2_B`.
3. Phone A: open the post. → The comment from Member A is shown. Screenshot `s3_A`.
4. Outsider: run `call $OUTSIDER "$API/v1/families/$FAMILY_A/moments"` and `call $OUTSIDER $API/v1/media/<mediaId of the T08 photo>`. → `HTTP 404` each, with the same body as for a random id. The same photo with no token: `curl -s -o /dev/null -w '%{http_code}\n' $API/v1/media/<mediaId>` → `401`. Save as `T08_api.txt`. (Routes from drafts #165, #176, #177; there is no public photo URL.)

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T09: A sends coordinates in the chat

**Needs:** #42 (location in chat), #27. The server side is already tested (`chat-message-types.e2e-spec.ts`, #150): the snapshot is stored once, never updated, and a changed resend gets `409`. If the send button (W3-T5) is missing, send the snapshot from the laptop as in T13 with `"type":"LOCATION","location":{"lat":10.7746,"lon":106.6925,"accuracy":15,"capturedAt":"<now, ISO>"}`, then do steps 2–3 on phone B, and note it in the result.

1. Phone A: in the family chat, send a location snapshot. → A location bubble is shown. Screenshot `s1_A`.
2. Phone B: tap the bubble. → The map opens at that point, with the time it was taken. Screenshot `s2_B`.
3. Wait 2 minutes and move phone A a little. Phone B: reopen the snapshot. → Same point. The snapshot does not follow phone A. Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T10: B is removed from the family

**Needs:** #30 (remove member API: draft #171; the app screen is not drafted). Run this last, or re-run the seed afterwards. Until the screen exists, do step 1 from the laptop: `call $OWNER -X DELETE $API/v1/families/$FAMILY_A/members/<Member A userId>` → `HTTP 204`.
**Start:** phone B signed in as Member A, the map and chat have loaded once.

1. Phone A: Family → members → remove Member A. → Member A is gone from the list. Screenshot `s1_A`.
2. Laptop: `call $MEMBER $API/v1/families/$FAMILY_A/members` and `call $MEMBER $API/v1/families/$FAMILY_A/locations`. → Both return `HTTP 404`. If Member A was sharing, `call $OWNER $API/v1/families/$FAMILY_A/locations` no longer shows a position for them (their share is `STOPPED` in the same transaction, #171). Save as `T10_api.txt`.
3. Phone B: pull to refresh, or reopen the app. → Family A's map, chat and feed are gone or show "no longer a member". Cached locations are cleared. Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T11: B signs in on another device

**Needs:** #21. Uses phone A as the "other device" for Member A.
**Start:** phone B (Member A) had a share and stopped it, or let it expire.

1. Phone B: start sharing for 5 minutes, then Stop Sharing.
2. Phone A: sign out, then sign in as Member A. → The share is shown as off. Nothing starts sharing by itself. Screenshot `s2_A`.
3. Laptop: `call $OWNER $API/v1/families/$FAMILY_A/locations`. → Member A is not sharing. Save as `T11_api.txt`.
4. Phone A: sign back in as Owner A.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T12: A client guesses another `family_id`

**Needs:** nothing. Runs from the laptop.

1. `call $OUTSIDER $API/v1/families/$FAMILY_A`, `.../members` and `.../locations`. → `HTTP 404` each, with the same error body as for a random UUID.
2. `call $OUTSIDER $API/v1/families/$(uuidgen | tr A-Z a-z)`. → `HTTP 404`, same body as in step 1.
3. Write: `call $OUTSIDER -X POST $API/v1/shares -H 'content-type: application/json' -d "{\"familyId\":\"$FAMILY_A\",\"expiry\":\"$(date -u -v+30M +%FT%TZ)\",\"commandId\":\"$(uuidgen)\"}"`. → `HTTP 404`. (`date -v` is macOS. On Linux use `date -u -d '+30 min' +%FT%TZ`.)
4. Control: `call $MEMBER $API/v1/families/$FAMILY_A`. → `HTTP 200`.

Save all output as `T12_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T13: The same `client_message_id` sent twice

**Needs:** #27 (group chat API, in review: #122). Runs from the laptop. The paths below match the chat controller; Swagger at `<api>/docs` is the reference.

1. `CONV=$(call $MEMBER $API/v1/families/$FAMILY_A/conversations/group | head -1 | jq -r .id)`
2. `ID=$(uuidgen)`, then send twice: `call $MEMBER -X POST $API/v1/conversations/$CONV/messages -H 'content-type: application/json' -d "{\"clientMessageId\":\"$ID\",\"body\":\"T13\"}"`. → `HTTP 201` both times, and both responses carry the same message `id`.
3a. Same `ID`, another body (`"body":"T13 changed"`). → `HTTP 409` with `"code":"CLIENT_MESSAGE_ID_REUSED"`, and nothing new is stored.
3. `call $MEMBER $API/v1/conversations/$CONV/messages`. → Exactly one `T13` message.
4. Phone B: open the chat. → One `T13` bubble. Screenshot `s4_B`.

Save as `T13_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T14: A fix with very low accuracy

**Needs:** #22 (map shows the accuracy flag from `/locations`).
**Start:** the seeded share by Owner A is active (re-run the seed if it expired).

1. Laptop: publish a 500 m sample on the seeded share (`SHARE` from the seed output):
   `call $OWNER -X PUT $API/v1/shares/$SHARE/location -H 'content-type: application/json' -d "{\"sampleId\":\"t14-$(date +%s)\",\"seq\":100,\"lat\":10.7746,\"lon\":106.6925,\"accuracy\":500,\"capturedAt\":\"$(date -u +%FT%TZ)\"}"`. → `HTTP 204`.
2. Phone B: open the Family sheet or wait up to 30 s. → Owner A is shown with "Low accuracy" (from the server's `accuracyLow`, #164), with no "arrived" or "is here" text. Screenshot `s2_B`.
3. Optional on device: phone A indoors, location set to approximate only, shares. → Same result.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T15: App A is force-stopped during a share

**Needs:** #21. The server-side expiry is on `main`.
**Start:** turn battery optimisation back on for phone A. Start a screen recording on phone B (`T15_B.mp4`).

1. Phone A: share with the family for **5 minutes**.
2. Phone B: refresh. → Owner A is fresh.
3. Phone A: Settings → Apps → FamilyConnect → Force stop. Note the time.
4. Phone B: refresh after 2 minutes. → `STALE` with "updated X min ago". No claim that A is live or still there. Screenshot `s4_B`.
5. After the 5 minutes are up, phone B refreshes. → Owner A is not sharing (the session expired on the server). Screenshot `s5_B`. Stop the recording.

| Result | Evidence | Issue |
|---|---|---|
| | | |

---

## 3. Flows A–E

Each flow reuses test steps above, so run it right after those tests and list only the extra steps.

### Flow A: Create a family and join with a code

**Needs:** #18, #19.

1. T01 steps 1–4 (QR join). Phone B is in the family. Phone A sees the new member, after a refresh or a realtime hint (#28).
2. Join by typing the code instead of scanning (New connection → Join with a code, draft #172). Use a fresh invite and phone B with another new account. → Joined. Screenshot `FA_s2_B`.
3. T01 steps 5–6 (replay and expiry). → The same member's replay succeeds with no duplicate member; another account and an expired code get "invalid or has expired".

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow B: Share, view the map, stop

**Needs:** #21, #22.

1. T02 steps 2–3.
2. Phone A: walk about 50 m. Phone B: refresh twice, a minute apart. → The marker moves and the timestamps change. Screenshot `FB_s2_B`.
3. T03 steps 1–3.
4. Offline stop (needs #39): start sharing, turn on airplane mode on phone A, tap Stop Sharing. → Phone A stops at once. Turn the network back on. → Phone B sees "not sharing" after a refresh. Screenshot `FB_s4_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow C: Post a moment with an attached place

**Needs:** #33, #34, #35, #36 (reactions).

1. T08 steps 1–3.
2. Phone B: add a reaction. Phone A sees it. Screenshot `FC_s2_A`.
3. Phone A: post a second moment with **no** location. → The post shows no place, and its detail shows no coordinates. Screenshot `FC_s3_A`.
4. Phone A: tap Post twice quickly on a third moment. → One post in the feed (idempotency key).

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow D: Chat while offline

**Needs:** #27, #39, #40.

1. T06 steps 1–3 (queued, then sent once).
2. Failure without endless retry: phone B (Member A) turns on airplane mode and queues `FD after removal`. Phone A removes Member A (T10 step 1). Phone B turns off airplane mode. → The message ends as failed, with no retry loop. Screenshot `FD_s2_B`. Do this only as part of T10, at the end of the run.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow E: Stale location / no signal

**Needs:** #22, #41.

1. Right after the seed: phone B opens the map. → Owner A is `FRESH` (newest seeded point under 2 minutes old). Screenshot `FE_s1_B`.
2. Wait 3 minutes and refresh. → `STALE`, "updated X min ago", and no guess such as "GPS off" or "app closed". Screenshot `FE_s2_B`.
3. Member A2 never shared. → Shown as "not sharing" or "no location yet", not as a stale marker. Screenshot `FE_s3_B`.
4. T15 steps 3–5 (force stop, then server-side expiry).

| Result | Evidence | Issue |
|---|---|---|
| | | |

---

## 4. Results table for 12-test-plan.md

After each run, copy this block to the end of [12-test-plan.md](../srs/12-test-plan.md) as a new section and fill it in. Use one block per run: `12.4` for the W4 staging run, `12.5` for the W5 `v1.0.0` run. Put a short reason in Notes for every `fail` or `blocked`.

```markdown
## 12.4. Results: <W4 staging | W5 v1.0.0>, <dd/mm/yyyy>

Tester: <name> · Phone A: <model>, Android <n> · Phone B: <model>, Android <n> · Network: <Wi-Fi / mobile> · App: <versionName> (<commit or tag>) · Server: <staging / production> (<commit or tag>)

| ID | Result | Evidence | Issue | Notes |
|---|---|---|---|---|
| T01 | | | | |
| T02 | | | | |
| T03 | | | | |
| T04 | | | | |
| T05 | | | | |
| T06 | | | | |
| T07 | | | | |
| T08 | | | | |
| T09 | | | | |
| T10 | | | | |
| T11 | | | | |
| T12 | | | | |
| T13 | | | | |
| T14 | | | | |
| T15 | | | | |
| Flow A | | | | |
| Flow B | | | | |
| Flow C | | | | |
| Flow D | | | | |
| Flow E | | | | |

Result: pass / fail / blocked. Evidence: file names from the run folder. Issue: the P0/P1/P2 bug or the blocking issue.
```
