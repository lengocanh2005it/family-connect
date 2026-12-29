# Device run runbook: flows A–E and T01–T15

Step-by-step script for running the end-to-end flows ([05-e2e-flows.md](../srs/05-e2e-flows.md)) and the mandatory tests T01–T15 ([12-test-plan.md §12.1](../srs/12-test-plan.md#121-mandatory-end-to-end-demos)) on two real phones.

- W4-B2 (#61): first run, on the `v1.0.0-rc9` release APK against the production server.
- W5-B1 (#64): second run, on the `v1.0.0` release APK. The final tag is #62.
- The demo recording (#68) can reuse the same preparation and accounts.

As of 29 Dec 2026 no run on real phones is recorded. The emulator runs are in [12-test-plan.md §12.4](../srs/12-test-plan.md#124-results-w4-b2-w4-b4).

The quoted UI labels were compared with the text of `v1.0.0-rc7` on 24 Dec 2026; the English texts are the same in `v1.0.0-rc9`. The UI labels in quotes are the labels on screen.

### Status

Every test and flow runs on `main`. The open issues below do not block a test; they only explain what you will not see, or what not to count as a failure.

| Test or flow | Open issue that still touches it | What it means for the run |
|---|---|---|
| T01–T15 | — | Fully runnable |
| Flow B | #102 F29 on real phones, #259 background sharing PoC | Updates every 15 to 90 s, foreground only. Updates pausing when the app is closed is the expected behaviour, not a failure |
| Flow C, Flow D | — | Albums (More → Albums) and Help (More → Ask for help) are not part of these flows |
| All | #369 demo polish | Fixed (#389, #411) and closed after an emulator check. Look once more on the phones: no placeholder text on sign-in, no "In 0 minutes" on a new comment, and no load error on phone B right after the removal in T10 |
| #64 run | #62 `v1.0.0` tag and final deploy | The second run waits for the tag |

## 1. Preparation (about 20 minutes)

### 1.1 Devices and build

| | Phone A | Phone B |
|---|---|---|
| Signed in as | Owner A | Member A |
| Role in §12.1 | "A": shares, posts, goes offline | "B": views, comments, gets removed |
| Needs | Location on, can toggle Wi-Fi and mobile data | A camera for the QR scan |

1. Install the same build on both phones: the release APK of [`v1.0.0-rc9`](https://github.com/lengocanh2005it/family-connect/releases/tag/v1.0.0-rc9) for #61, of `v1.0.0` for #64. A debug build is signed with another key: uninstall it first. Write down its `versionName` and the commit or tag.
2. Check that the build points at the server you test (`API_BASE_URL` of the build).
3. Check that the API answers: open `<api>/health` in the phone browser. You should see `{"status":"ok"}`.
4. Turn off battery optimisation for the app on phone A, so the OS does not stop it in the middle of a test. Undo this for T15.
5. Set both phones to automatic time. Freshness is computed against the server clock.
6. Switch both phones' Family Connect app to English first: on the sign-in screen, open the language picker and choose **English**. This ensures the UI labels in quotes below match what you see. (F30 App Language, #402)
7. Optional, never on production: set `MIN_SUPPORTED_APP_VERSION=9.0.0` on a test API and restart it. Open the app on phone B. → A blocking "Update Family Connect" screen with "You're using version …", "Update app" and "View cached data". Tap "View cached data". → The app is back and screens keep what they showed. Screenshot `<run>_SEC15_B.png`. Reset the variable and restart before any other step.

### 1.2 Accounts and data

There is no demo seed on `main`. Register the accounts in the app (Sign in → "Sign up" → Your name, Email, Password → "Create account"; it returns to Sign in with the email prefilled → "Sign in"). Use `@demo.familyconnect.test` emails and generated passwords. If an email is already registered from an earlier run, add a suffix such as `-2212`.

| Account | Email prefix | Use |
|---|---|---|
| Owner A | `owner-a` | Phone A. Creates Family A in T01 |
| Member A | `member-a` | Phone B. Joins Family A by QR in T01 |
| Member A2 | `member-a2` | Optional. Second member of Family A for the recipient check (T02 step 5) |
| Outsider B | `outsider-b` | Creates Family B in T01. Used for every "another family" check (T08, T12) |
| Member B | `member-b` | Joins Family B by typed code in T01 |

A profile belongs to at most one active Family. Creating or joining a second one is refused ("You already belong to a Family"), so each account above has one role only.

Keep the passwords in your own notes, not in the repo, an issue or an AI agent.

Rules for every run:

- Use synthetic data only: demo accounts, test photos (a plant, a mug), test captions. Never use a real person's name, face or address.
- To run outdoors, walk around a public place. Never share from, or save a place at, a home or school address. For check-in (T07), save the place "Demo School" at a public spot such as a park.

### 1.3 API helper (laptop)

Some checks are faster with `curl` than with a phone. Tokens expire, so log in again when you get a `401`. Never paste a token or password into an AI agent.

```bash
export API=https://<api-host>        # no trailing slash
login() {  # usage: login owner-a ; asks for the password without echoing it
  read -rs "pw?password for $1: "; echo
  curl -s "$API/v1/auth/login" -H 'content-type: application/json' \
    -d "{\"email\":\"$1@demo.familyconnect.test\",\"password\":\"$pw\"}" | jq -r .accessToken
}
call() { curl -s -w '\nHTTP %{http_code}\n' -H "authorization: Bearer $1" "${@:2}"; }
OWNER=$(login owner-a); MEMBER=$(login member-a); OUTSIDER=$(login outsider-b)
# after T01, when both families exist:
FAMILY_A=$(call $OWNER $API/v1/families | head -1 | jq -r '.[0].id')
FAMILY_B=$(call $OUTSIDER $API/v1/families | head -1 | jq -r '.[0].id')
```

(`read -rs "pw?..."` is zsh syntax. In bash use `read -rsp "password for $1: " pw`.) Swagger at `<api>/docs` is the reference for every route.

### 1.4 Evidence

- Folder: one per run, for example `w5-rc9/` or `w5-v1.0.0/`, in the team's shared drive. Not in git.
- Screenshot name: `<run>_<ID>_s<step>_<phone>.png`, for example `w4_T03_s2_B.png`. Use the step number from this runbook and the phone letter, or `api` for terminal output.
- Screen recording: `<run>_<ID>_<phone>.mp4`. Record only where a step says so (T05, T06, T15).
- API output: paste the `call ...` output into `<run>_<ID>_api.txt`. Delete the `Bearer` token first.
- Run log: start each run with one line saying date, tester, phone A model and Android version, phone B model and Android version, network (Wi-Fi or mobile), app `versionName`, and server commit or tag.
- Bugs: every `fail` gets an issue labelled P0, P1 or P2 with the screenshot attached. Put the issue number in the result cell.

### 1.5 Recording results

Record each result in the "Real devices" column of the results table in [12-test-plan.md §12.4.2](../srs/12-test-plan.md). Result values are `pass`, `fail` or `blocked`. `blocked` means a feature or device is missing: name the issue. Put a short reason for every `fail` or `blocked`. A step run from the laptop instead of the phone counts as `pass` only for its server-side check; say so in the notes.

### 1.6 Suggested order and shared terms

To avoid redoing setup, run: T01/Flow A → T12 → T13 → T02 → T14 → T03 → Flow B → T07 → T08 → Flow C → T09 → T04 → T05 → T06 → Flow D step 1 → T11 → Flow E → T15 → T10 with Flow D step 2 (last, because it removes phone B from the family).

- **Open the family list** on a phone: Map → the bottom chip "Family locations, N live". Tapping a person opens their card: "Updated just now" (or the age), "Live" or "Last seen", "±N m", and "Chat now".
- **Refresh the map** on phone B: open the family list, or wait up to 15 s. The map polls the server every 15 s while it is visible.
- **Freshness**: a person is "Live" for up to 2 minutes after the server received their last sample, then "Last seen" with the age.
- **Updates**: a share sends a fix at start, then every 15 to 90 s depending on movement, accuracy and battery, **only while the app is in the foreground**. The sharing bar says "Updates pause when the app is closed". Keep phone A's app on screen when a step needs a Live marker.
- **Start a share** on phone A: Map → "Share my location" → 15 min / 30 min / 1 hour / Custom → "Everyone" or individual people → "Share with everyone" (or the button for the people picked). The bar reads "Your family can see you · until HH:mm · ±N m · Updates pause when the app is closed".
- **Stop a share**: tap "Stop sharing location" on the bar. There is no confirm.
- **Family screen**: the family list chip → "Manage Families".
- **Sign out**: Settings (gear) → "Stop All Sharing and Sign Out" or "Sign Out Only" → "Confirm".

---

## 2. Tests T01–T15

### T01: Owner A creates a family, B joins through the QR

**Start:** both phones signed out. Register the accounts of §1.2 as you go.

1. Phone A: sign up and sign in as Owner A. Map → family list chip → "Manage Families" → "Create Family", name it `Family A`. → The Family screen lists Owner A as the only member, as Owner. Screenshot `s1_A`.
2. Phone A: "Invite to Family" → "Create code". → A QR, the code as `XXXX-XXXX-XXXX-XXXX`, its expiry, "Share invite" and "New code". Screenshot `s2_A`.
3. Phone B: sign up and sign in as Member A. Map → family list chip → "Manage Families" → "Join family" → "Scan QR code", scan phone A's screen. → "Check code" shows "Family: Family A", "Invited by Owner A" and the expiry. Nothing is joined yet. Screenshot `s3_B`.
4. Phone B: "Join family". → Family A opens. Phone A: tap "Refresh" on the Family screen. → Member A is listed as a Member. Screenshots `s4_A`, `s4_B`.
5. Replay: phone B enters the same code again. → Family A opens again or the app says "You already belong to this Family"; nothing new is created, and after "Refresh" phone A still lists Member A once. Screenshot `s5_B`.
6. Used code: phone B signs out ("Sign Out Only"), signs up as Member A2 and types the same code. → "This invite code was already used. Ask the Family Owner for a new one.", no new member. Screenshot `s6_B`. Optional for T02 step 5: phone A taps "New code", Member A2 joins with it.
7. New family, manual entry: phone A signs out and signs up as Outsider B; creates `Family B` and a code. Phone B signs out and signs up as Member B; "Join family", **type** the code in lowercase and without dashes → "Check code" → "Join family". → Joined Family B. Screenshot `s7_B`.
8. Expired code: create a code, wait until its expiry (15 minutes by default) or use a code from an earlier day, and check it on phone B. → "This code has expired." or "This invite code is no longer available. Ask the Family Owner for a new one.", no new membership. Screenshot `s8_B`.
9. Revoked code (laptop; the app has no revoke button, "New code" leaves the old code usable until it expires or is used): as Owner A, `call $OWNER -X POST $API/v1/families/$FAMILY_A/invites -H 'content-type: application/json' -d '{}'` → note `token`; `call $OWNER $API/v1/families/$FAMILY_A/invites` → note its `id`; `call $OWNER -X POST $API/v1/families/$FAMILY_A/invites/<id>/revoke` → `HTTP 200` with `revokedAt`. Claim it: `call $OUTSIDER -X POST $API/v1/invites/claim -H 'content-type: application/json' -d '{"token":"<token>"}'` → refused (`410 INVITE_UNAVAILABLE`, or `409 ALREADY_IN_FAMILY` since Outsider B has a family; either way no membership). Save as `T01_api.txt`.
10. Sign phone A back in as Owner A and phone B as Member A.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T02: A shares a location, B opens the map

**Start:** phone A = Owner A, phone B = Member A, both in Family A, location on for phone A.

1. Phone A: tap "Share my location". If location is not allowed yet, the app shows the explainer first ("Continue" / "Not now") and then the OS dialog.
2. Phone A: 30 min → "Share with everyone" ("Everyone" is already selected; tapping it clears the selection). → The bar "Your family can see you · until HH:mm · ±N m · Updates pause when the app is closed". Screenshot `s2_A`. Keep phone A's app on screen.
3. Phone B: open the family list and tap Owner A. → A card with "Updated just now", "Live" and "±N m". Screenshot `s3_B`.
4. Only permitted data: `call $OUTSIDER $API/v1/families/$FAMILY_A/locations`. → `HTTP 404`. Save as `T02_api.txt`.
5. Recipients (needs Member A2 in Family A, T01 step 6): stop, then share again and pick only Member A2. Phone B refreshes. → No location for Owner A on phone B. Screenshot `s5_B`. Stop that share and start one with "Everyone" for T14 and T03.
6. Battery level (F25, not part of the T02 result): with the "Everyone" share active and phone A's app on screen, phone B refreshes and opens Owner A. → The card shows "N% at last update", and N matches phone A's battery level at that time. It must not read as a live value. Screenshot `s6_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T03: A taps Stop Sharing

**Start:** phone A is sharing with everyone.

1. Phone A: tap "Stop sharing location". → The bar disappears, with no confirm. Screenshot `s1_A`.
2. Phone B: refresh the map and open Owner A. → "Sharing off" or "Not sharing their location with you", no live location. Screenshot `s2_B`.
3. Server check: `call $MEMBER $API/v1/families/$FAMILY_A/locations`. → Owner A has status `SHARING_OFF` and no position. Save as `T03_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T04: A revokes location permission

**Start:** phone A has location allowed and is sharing.

1. Phone A: Android Settings → Apps → FamilyConnect → Permissions → Location → Don't allow. Return to the app.
2. Phone A: → No crash. The app says location access is off and sharing stopped ("Location access is off, so sharing stopped."), the bar is gone, and the map shows "Get location". Screenshot `s2_A`.
3. Phone B: refresh. → Owner A shows "Sharing off", not Live. Screenshot `s3_B`.
4. Phone A: send a chat message in "Messages" → "Family group chat" and open the feed. → Both work. Screenshot `s4_A`.
5. Phone A: tap "Get location" → explainer → "Continue" → the OS dialog → allow while using the app. → The location comes back. The old share does **not** restart by itself. Optional: Location off in Quick Settings has the same effect as the revoke.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T05: A loses the network for 5 minutes

**Start:** phone A is sharing with everyone, app on screen. Phone B is on the map. Start a screen recording on phone B (`T05_B.mp4`).

1. Phone A: turn off Wi-Fi and mobile data. Keep location on. Note the time.
2. Phone A: open "Messages" → "Family group chat". → The banner "You're offline" and the cached messages. Type a draft, swipe the app away, reopen the chat. → The draft is back. Open the feed. → The cached posts. Screenshot `s2_A`.
3. Phone B: after 2 minutes, refresh and open Owner A. → "Last seen" with the age, never "Live". Screenshot `s3_B`.
4. When 5 minutes have passed, phone B refreshes. → Still "Last seen", and the age has grown. Screenshot `s4_B`. Stop the recording.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T06: A restores the network

**Start:** directly after T05, phone A still offline and still sharing. Start a screen recording on phone A (`T06_A.mp4`).

1. Phone A, still offline: send `T06 one` and `T06 two` in the family chat. → Both show "Waiting to send". Screenshot `s1_A`.
2. Phone A: turn Wi-Fi or mobile data back on. → Both are delivered about 5 s after the network returns and the chips go away. Stop the recording.
3. Phone B: open the chat. → Each message appears exactly once, in order. Screenshot `s3_B`.
4. Phone A: keep the app on screen. Phone B: refresh within a minute. → Owner A is "Live" again at the current point; no burst of old samples is replayed. Screenshot `s4_B`. Stop the share.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T07: A checks in manually

**Start:** phone A = Owner A, location allowed.

1. Phone A: Settings (gear) → "Saved Places" → "Add a place" → Name `Demo School`, an Arrival radius (for example 150 m), "Entire family" → "Pick on map" → move to a public spot → "Use this point" → "Save place". → Listed. A place saved with "Only me" is visible to its creator only.
2. Phone A: Settings → "Check-in & Timeline" → "Choose a saved place" → `Demo School` → "Check in". → The timeline shows "Checked in" with "Manual · Verified" or "Manual · Not verified". Screenshot `s2_A`. It is VERIFIED only when the fix is inside the radius with accuracy ≤ 100 m; away from the spot, or with a poor fix, it is UNVERIFIED.
3. Phone B: Settings → "Check-in & Timeline". → The same event with "Manual" and the same verification. Screenshot `s3_B`.
4. Phone A: "Check out". Phone B: reopen the timeline. → The "Checked out" event is shown. Screenshot `s4_B`.
5. Optional, laptop: `call $MEMBER "$API/v1/families/$FAMILY_A/checkins?limit=5"` → the two events, `source` `MANUAL`. Save as `T07_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T08: A posts a photo and a place tag, B comments

1. Phone A: Map → "Create post" → "Tap to take a photo" (the camera opens), photograph a test object → Done → turn on "Add location" (it shows a place label) → caption `T08` → "Post". → The post is in the feed. Screenshot `s1_A`.
2. Phone B: open the feed. → The same photo, caption and place label. "Comments" → "Write a comment…" → `T08 comment` → "Send comment". Screenshot `s2_B`.
3. Phone A: open the post's comments. → Member A's comment is shown. Screenshot `s3_A`.
4. Outsider, laptop: `call $MEMBER "$API/v1/families/$FAMILY_A/moments"` → note the T08 photo's media id. Then `call $OUTSIDER "$API/v1/families/$FAMILY_A/moments"` and `call $OUTSIDER $API/v1/media/<mediaId>`. → `HTTP 404` each, with the same body as for a random id. With no token: `curl -s -o /dev/null -w '%{http_code}\n' $API/v1/media/<mediaId>` → `401`. Save as `T08_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T09: A sends coordinates in the chat

1. Phone A: in the family chat, tap the current-location button in the composer, allow location if asked, and send. → A location card with its capture time and accuracy. Screenshot `s1_A`.
2. Phone B: tap the card. → A "Snapshot location" map at that point. Screenshot `s2_B`.
3. Wait 2 minutes and move phone A a little. Phone B: reopen the card. → Same point and time. The snapshot does not follow phone A, and no share started. Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T10: B is removed from the family

Run this last: it removes phone B from Family A.
**Start:** phone B signed in as Member A; its map and chat have loaded once.

1. Phone A: Family screen → "Remove Member A" → "Remove member?" → "Remove". → Member A is gone from the list. Screenshot `s1_A`.
2. Laptop: `call $MEMBER $API/v1/families/$FAMILY_A/members` and `call $MEMBER $API/v1/families/$FAMILY_A/locations`. → `HTTP 404` each. If Member A was sharing, `call $OWNER $API/v1/families/$FAMILY_A/locations` no longer shows a position for them. Save as `T10_api.txt`.
3. Phone B: reopen the app, then open the map, "Messages" and the feed. → Family A's chat, members and posts are no longer shown; the app shows no Family ("You don't belong to a Family yet." or "This Family is no longer available."). Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T11: B signs in on another device

Phone A is the "other device" for Member A.
**Start:** phone B = Member A, phone A = Owner A, nobody sharing.

1. Phone B: share for 15 min, then "Stop sharing location".
2. Phone A: Settings → "Stop All Sharing and Sign Out" → "Confirm", then sign in as Member A. → No sharing bar; nothing starts sharing by itself. Screenshot `s2_A`.
3. Laptop: `call $MEMBER $API/v1/me/privacy` → `sessions` is empty. `call $OWNER $API/v1/families/$FAMILY_A/locations` → Member A is `SHARING_OFF`. Save as `T11_api.txt`.
4. Stop from the other device: phone B (Member A) shares for 15 min. Phone A (still Member A): Settings → "Stop All Sharing and Sign Out" → "Confirm" ("Stops location sharing on all your devices."). Phone B: swipe the app away and reopen it. → The bar is gone ("Location sharing had already ended, so it stays off.") and no new share starts. Screenshot `s4_B`. A phone shows a sharing bar only for a share it started itself; a share started on phone B is not shown on phone A.
5. Phone A: sign back in as Owner A.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T12: A client guesses another `family_id`

Runs from the laptop.

1. `call $OUTSIDER $API/v1/families/$FAMILY_A`, `.../members` and `.../locations`. → `HTTP 404` each, with the same error body as for a random UUID.
2. `call $OUTSIDER $API/v1/families/$(uuidgen | tr A-Z a-z)`. → `HTTP 404`, same body as in step 1.
3. Write: `call $OUTSIDER -X POST $API/v1/shares -H 'content-type: application/json' -d "{\"familyId\":\"$FAMILY_A\",\"expiry\":\"$(date -u -v+30M +%FT%TZ)\",\"commandId\":\"$(uuidgen)\"}"`. → `HTTP 404`. (`date -v` is macOS. On Linux use `date -u -d '+30 min' +%FT%TZ`.)
4. Control: `call $MEMBER $API/v1/families/$FAMILY_A`. → `HTTP 200`.

Save all output as `T12_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T13: The same `client_message_id` sent twice

Runs from the laptop; step 4 on phone B.

1. `CONV=$(call $MEMBER $API/v1/families/$FAMILY_A/conversations/group | head -1 | jq -r .id)`
2. `ID=$(uuidgen)`, then send twice: `call $MEMBER -X POST $API/v1/conversations/$CONV/messages -H 'content-type: application/json' -d "{\"clientMessageId\":\"$ID\",\"body\":\"T13\"}"`. → `HTTP 201` both times, and both responses carry the same message `id`.
3. Same `ID`, another body (`"body":"T13 changed"`). → `HTTP 409` with `"code":"CLIENT_MESSAGE_ID_REUSED"`, and nothing new is stored.
4. `call $MEMBER $API/v1/conversations/$CONV/messages`. → Exactly one `T13` message. Phone B: open the chat. → One `T13` bubble. Screenshot `s4_B`.

Save as `T13_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T14: A fix with very low accuracy

A real phone can produce a low-accuracy fix on its own: indoors, away from windows, or with the app's location set to approximate (Android Settings → Apps → FamilyConnect → Permissions → Location → turn off "Use precise location"). The same can turn a T07 check-in UNVERIFIED or make T02 show a large "±N m"; that is correct behaviour, not a failure.

1. On device: phone A, location set to approximate, shares with everyone, app on screen. Phone B: refresh and open Owner A. → "±N m · Low accuracy" (over 100 m), and no "arrived" or "is here" text. Screenshot `s1_B`. Turn precise location back on afterwards.
2. Laptop, deterministic: with a share by Owner A active, get its id: `SHARE=$(call $OWNER $API/v1/me/privacy | head -1 | jq -r '.sessions[0].id')`. Press Home on phone A so it stops sending. Publish a 500 m sample at a public spot:
   `call $OWNER -X PUT $API/v1/shares/$SHARE/location -H 'content-type: application/json' -d "{\"sampleId\":\"t14-$(date +%s)\",\"seq\":1000000000,\"lat\":10.7769,\"lon\":106.7009,\"accuracy\":500,\"capturedAt\":\"$(date -u +%FT%TZ)\"}"`. → `HTTP 204`. The high `seq` keeps later phone samples from replacing it, so stop this share after the test.
3. Phone B: refresh and open Owner A. → "±500 m · Low accuracy", no "arrived" text. Screenshot `s3_B`. Save the API output as `T14_api.txt`.
4. Low battery (F25, not part of the T14 result): repeat the command of step 2 with `\"seq\":1000000001` and `\"batteryPct\":14` added to the body. → `HTTP 204`. Phone B: refresh and open Owner A. → "14% at last update · Battery was low", and no notification on phone B. Screenshot `s4_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T15: App A is force-stopped or uninstalled during a share

**Start:** turn battery optimisation back on for phone A. Start a screen recording on phone B (`T15_B.mp4`).

1. Phone A: share with everyone for **5 minutes** ("Share my location" → Custom, end time now + 5 min).
2. Phone B: refresh. → Owner A is "Live".
3. Phone A: Android Settings → Apps → FamilyConnect → Force stop. Note the time.
4. Phone B: refresh after 2 minutes. → "Last seen" with the age. No claim that A is live or still there. Screenshot `s4_B`.
5. After the 5 minutes are up, phone B refreshes. → Owner A is "Sharing off" (the session expired on the server). Screenshot `s5_B`. Stop the recording. Reopen the app on phone A. → No sharing bar.

**Uninstall variant.** Keep the same build's APK on phone A so you can reinstall it. Start a new screen recording on phone B (`T15u_B.mp4`).

6. Phone A: share with everyone for **5 minutes** again. Phone B: refresh. → Owner A is "Live".
7. Phone A: Android Settings → Apps → FamilyConnect → Uninstall, and confirm. Note the time.
8. Phone B: refresh after 2 minutes. → "Last seen" with the age, and no guess such as "uninstalled" or "app closed". Screenshot `s8_B`.
9. After the 5 minutes are up, phone B refreshes. → Owner A is "Sharing off". Screenshot `s9_B`. Stop the recording.
10. Phone A: reinstall the same APK and sign in as Owner A. → No sharing bar, and nothing starts sharing by itself. Screenshot `s10_A`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

---

## 3. Flows A–E

Each flow reuses test steps above, so run it right after those tests and list only the extra steps.

### Flow A: Create a family and join with a code

1. T01 steps 1–4 (create, QR, confirm with "Check code", join, Owner refreshes).
2. T01 step 7 (typed code, lowercase and without dashes, new Family).
3. T01 steps 5, 6 and 8. → The same member's replay adds no duplicate member; another account with a used code and an expired code are refused.
4. Phone A: "Share invite" on the invite screen. → The system share sheet opens with the invite. Screenshot `FA_s4_A`. Do not send it outside the test phones.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow B: Share, view the map, stop

1. T02 steps 1–3.
2. Phone A: keep the app on screen and walk about 100 m in a public place. Phone B: watch Owner A. → The location moves every 15 to 30 s while phone A moves, and stays "Live". Then press Home on phone A for 3 minutes. → Phone B shows "Last seen" two minutes after the last sample (updates pause when the app is closed). Reopen the app on phone A. → "Live" again within about 30 s. Screenshot `FB_s2_B`.
3. T03 steps 1–3.
4. Offline stop: start sharing, turn on airplane mode on phone A, tap "Stop sharing location". → Capture and uploads stop at once; the stop is confirmed with the server once the network is back (it retries by itself). Turn the network back on and wait about a minute. Phone B refreshes. → "Sharing off". Screenshot `FB_s4_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow C: Post a moment with an attached place

1. T08 steps 1–3.
2. Phone B: tap a reaction on the post, tap it again to remove it, tap another to change it. Phone A refreshes the feed. → The count matches. Screenshot `FC_s2_A`.
3. Phone A: post a second moment with "Add location" **off**. → The post shows no place, and its detail shows no coordinates. Screenshot `FC_s3_A`.
4. Phone A: tap "Post" twice quickly on a third moment. → One post in the feed.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow D: Chat while offline

1. T06 steps 1–3 (queued as "Waiting to send", then delivered once).
2. Phone A: offline, type a draft in a DM ("Messages" → a person), force-stop the app, reopen. → The draft is back.
3. Failure without endless retry (only as part of T10, at the end of the run): phone B (Member A) turns on airplane mode and sends `FD after removal`. → "Waiting to send". Phone A removes Member A (T10 step 1). Phone B turns off airplane mode. → The message is not delivered and is not retried in a loop: the server refuses it (`404`) and the app drops the queued message with that family's chat. Phone A's chat never shows it. Screenshot `FD_s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow E: Stale location / no signal

1. Phone A shares with everyone, app on screen. Phone B opens Owner A. → "Live", "Updated just now". Screenshot `FE_s1_B`.
2. Phone A: press Home. Wait 3 minutes. Phone B refreshes. → "Last seen" with the age, and no guess such as "GPS off" or "app closed". Screenshot `FE_s2_B`.
3. Member A2 (or any member who never shared). → Shown as not sharing, not as a stale location. Screenshot `FE_s3_B`.
4. T15 steps 3–5 (force stop, then server-side expiry).

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Extra: new in `v1.0.0-rc5` to `v1.0.0-rc9`

Not part of T01–T15. Run it while both phones are still in Family A, before T10.

1. Update: on a phone that has an earlier release APK installed and signed in, install `v1.0.0-rc9` over it. → Still signed in, and the chats and posts are still there. Screenshot `X_s1`.
2. Profile picture: phone A: Settings (gear) → "Add photo" → choose a test image, never a real face. → "Photo saved. Your Family can see it." Phone B: open "Messages". → Owner A's picture instead of the initial. Screenshots `X_s2_A`, `X_s2_B`.
3. Phone A: "Remove photo". → "Photo removed." Phone B: reopen "Messages". → The initial again. Screenshot `X_s3_B`.
4. Language: phone A: Settings → Language → "Tiếng Việt". → The whole app is in Vietnamese at once and stays so after a restart. Switch back to English. Screenshot `X_s4_A`.
5. Map: zoom in on a city. → Parks, water and place icons in colour, white to grey roads, with street names. Screenshot `X_s5_A`.
6. Picture on the map: phone A adds a photo again (step 2) and shares its location. Phone B: open the map. → Owner A's pin shows the picture, and still does when it is selected or marked "Last seen". Remove the photo afterwards. Screenshot `X_s6_B`.
7. Loading: open the Feed and "Messages" on a slow connection. → Grey placeholder rows, then the content. Sending a message, a reaction and a check-in give a short vibration (if the phone has touch vibration on).
8. Start offline: phone A: swipe the app away, wait at least 16 minutes, turn on airplane mode, then open the app. → **Not** the sign-in screen: the saved chats and posts are shown. Turn the network back on. → New messages load without signing in. Screenshot `X_s8_A`.
9. Chat right after joining (do this in T02, on accounts without a Family): open the app on both phones, then create the Family on phone A and join it on phone B, without leaving the app on phone B. Open the family chat on both and send a message from each. → Each message appears on the other phone within a few seconds, without leaving the chat. Recording `X_s9.mp4`.
10. Check-in with a slow GPS (#430): phone A stands at a saved place, with location just turned on. Check in. → "Verified" when a fix accurate to 100 m or better arrives within 7 seconds. Screenshot `X_s10_A`.
11. Direct message offline (#431): phone A opens a direct conversation, then swipes the app away, turns on airplane mode and opens the app again. → The conversation opens with its saved messages. Screenshot `X_s11_A`.

| Result | Evidence | Issue |
|---|---|---|
| | | |
