# Device run runbook: flows A–E and T01–T15

Step-by-step script for running the end-to-end flows ([05-e2e-flows.md](../srs/05-e2e-flows.md)) and the mandatory tests T01–T15 ([12-test-plan.md §12.1](../srs/12-test-plan.md#121-mandatory-end-to-end-demos)) on two real phones.

- W4-B2 (#61): first run, on staging.
- W5-B1 (#64): second run, on the `v1.0.0` release APK and the production server.
- The demo recording (#68) can reuse the same preparation and accounts.

A step marked **(needs #N)** depends on a feature that was not on `main` when this runbook was written. If that issue is still open on the day of the run, mark the test `blocked` and name the issue. Do not try to work around it.

### Status of the needed issues (1 Dec 2026, drafts up to #202)

Checked against `main`, the open pull requests and the issue tracker. *In review* means the code exists in an open PR with green CI (all of Văn Bảo's PRs also pass together on the integration branch #161). *Draft* means the code exists in a draft PR that its owner may still change or close. Either one is usable on the day of the run only once merged and deployed, **together with every PR below it in its stack**. `<!-- PENDING: … -->` names what has no PR yet and who owns it. Re-check this table the day before each run.

**Stacks.** `A → B` means B is stacked on A, so A merges first. Short names used below:

| Name | Chain | Owner |
|---|---|---|
| API chat | #78 → #112 → #122 → #123 → #134 → #142 → #144 → #145 → #146 → #149 → #150 (merge order and the realtime/notification PRs #116, #120, #121, #126-#128 in the body of #161) | Văn Bảo, in review |
| App chat | #130 → #131 → #139 → #141 → #143 → #151 → #160 → #162 (realtime client #135 → #136 → #137 inside #143) | Văn Bảo, in review |
| Map stack | #164 → #188 → #189 → #190; #164 → #186; #164 → #191; #190 → #197 (updates every 30 s); #190 → #201 (reconcile and stop on revoke, includes #191) | Huy (#164, #189, #190, #191, #197, #201), Ngọc Anh (#188), Tuấn Anh (#186) |
| Members app | #164 → #188 → #195 (leave, transfer, remove) | Ngọc Anh |
| Invite link | API #199 on `main` (`/join` page, `assetlinks.json`); app #172 → #179 → #200 (App Link) | Ngọc Anh |
| Photo stack | API chat → #165 → #166; App chat → #167 | Tuấn Anh (#165), Văn Bảo (#166, #167) |
| API integration | #166 → #202, which merges #168 → #169 → #170, #171, #176 → #177 → #178 → #185 and #173 → #174 → #175 and adds the notification and hint wiring | Văn Bảo (#202); parents by their owners |
| Moments app | #167 → #180 → #182 → #187 | Huy, Tuấn Anh, Ngọc Anh |
| Offline app | #167 → #181 → #183 → #184 → #193 | Huy |

The map stack starts from `main` and the moments and offline stacks start from #167, so a build with both needs them merged into one branch. Until then, a phone build from one stack does not have the screens of the other. The same holds for siblings: #197 and #201 both sit on #190, and #195 sits on #188, so the run build needs all three merged together.

| Issue | Feature | Status on 1 Dec | Runnable once these merge | Used by |
|---|---|---|---|---|
| #16 | Register in the app | In review (#119) | #119 | T01 |
| #18 | Create a family in the app | Draft #188 (Ngọc Anh): `POST /v1/families` with one `requestId` per create (a retry of the same name reuses it), then the members screen with the caller as Owner. Entry: Messages → + → Create group | #164 → #188 | T01, Flow A |
| #19 | QR invite and join | Invite creation API on `main`. Claim and Owner revoke: draft #168 → #169 → #170 (Ngọc Anh). Join by typed code: draft #172. QR: draft #179 on #172 (Ngọc Anh): New connection → Invite with QR shows the QR `https://<host>/join#<code>`, the typed code and a countdown (900 s, renewed up to 3 times); Join a family → Scan QR code uses the Google code scanner (no camera permission) and rejects any other QR without a server call. Invite link: draft #199 (`GET /join` page reads the code from the fragment, makes no request, offers "Open in FamilyConnect"; `/.well-known/assetlinks.json` from `ANDROID_APP_PACKAGE` and `ANDROID_APP_SHA256_FINGERPRINTS`) and draft #200 on #179 (verified App Link and `familyconnect://join?code=` open the Join screen with the code prefilled; nothing is claimed until Join) | API #168 → #169 → #170; app #172 → #179; link: #199 and #179 → #200 | T01, Flow A (step 4: link) |
| #21 | Start and stop sharing from the app | API on `main`. Draft #189 (Huy, with Tuấn Anh): one fix (20 s timeout, permission must already be granted from the map's location button), then `POST /v1/shares` and one `PUT .../location`. Durations 15 min, 30 min, 1 hour or a custom end time. Stop bar on the map for the whole share. The share is saved per profile, restored after process death, stopped on sign-out, and a second share cannot start while one is active. Without #197 there are no periodic updates and the marker is `STALE` two minutes after the start | #164 → #188 → #189 (server stop fix: #117 → #156) | T02, T03, T11, T15, Flow B |
| #22 | Map reads `/locations` | Draft #164 (Huy): reads `GET /v1/families/{id}/locations` every 30 s while visible and when the Family sheet opens; badge from the server's `freshness`; `accuracyLow` from the server; no pull-to-refresh | #164 | T02, T14, Flow B, Flow E |
| #23 | Choose recipients | Draft #190 (Huy, with Tuấn Anh): "Everyone" or picked members, sent as `recipients`; a retry resends the same recipients. Changing recipients of a running share is not possible (`PATCH /v1/shares/:id` is a stub on `main`) | #164 → #188 → #189 → #190 | T02 step 5 |
| #27 | Group chat | API in review (API chat); app in review (App chat) | API chat, App chat | T04, T06, T09, T13, Flow D |
| #28 | Realtime hints | API in review (#120-#128, #142); app in review (#135-#137, #143) | API chat, App chat | Flow A step 1 (optional) |
| #30 | Remove a member | API: leave, transfer ownership and remove member with revocation in one transaction, draft #171 (Ngọc Anh, stacked on #166). App: draft #195 on #188 (Ngọc Anh): on the members screen the Owner has "Make owner" and "Remove" for each other member, anyone has "Leave family" (an Owner with other members must choose a new owner first); after a leave, or a `404` meaning "no longer a member", the app drops that family's local data and returns to the map with a toast | API chat → #165 → #166 → #171; app #164 → #188 → #195 | T10, Flow D step 2 |
| #32-#36 | Photo storage, moments, feed, comments, reactions | API: media #165; post, feed, edit, delete, comments #176 → #177 → #178 (Tuấn Anh); reactions #185 (Huy). App: feed, post (1-10 photos, typed place), detail and comments, draft #180 (Huy, Tuấn Anh, Ngọc Anh); reaction bar, draft #187 (Ngọc Anh) | API #165 → #176 → #177 → #178 → #185; app #167 → #180 (→ #182 → #187 for reactions) | T04 step 4, T08, Flow C |
| #38-#41 | Room cache, outbox, drafts, offline UI | Drafts (Huy): Room cache #181 (chat, members, inbox; sync cursor saved; purge on sign-out and on a family `404`), outbox #183 (chat sends only, WorkManager, same `clientMessageId`), offline banner and "Sending…" / "Not sent" chips on the chat screens #184, message drafts #193. Moments are not cached and the feed has no banner on this stack | Offline app (#167 → #181 → #183 → #184 → #193) | T05, T06, Flow B step 4, Flow D |
| #42 | Location in chat | API in review (#150); app shows the bubble (#162). Send button: draft #192 on #167 (Tuấn Anh): one fix, a text preview, nothing sent until Send; tapping a card centers the map on it. Photo in chat: drafts #166 (API) and #167 (app), Văn Bảo, need #165 | API chat; App chat → #167 → #192 | T09 |
| #44, #45 | Saved places, check-in | API: places #173, check-in #174, timeline #175 (Tuấn Anh, stacked on #142). App: draft #182 (Tuấn Anh): Places screen (map-pin button on Home), places with typed coordinates, Check in / Check out with the current fix only if location is already allowed, timeline with `MANUAL` and `VERIFIED`/`UNVERIFIED` | API #142 → #173 → #174 → #175; app #167 → #180 → #182 | T07 |
| #48 | Context screen | Draft #186 (Tuấn Anh): network, permission, Location setting, last fix, battery, own share and own latency; interval from a fixed 30 s policy | #164 → #186 | (optional) T05 step 1 |
| #50 | Permission revoke recovery | Draft #191 (Huy): revoke or Location off stops the map's fix and shows a banner with a settings link; approximate keeps coarse fixes; resumes by itself. Stop on revoke: draft #201 (Huy): a revoke or Location off also stops an active share (retried on the next change if offline), shows a toast, never resumes it; approximate or offline keep it | #164 → #191; stop on revoke: #164 → #188 → #189 → #190 → #201 | T04 |
| #21, #50 | Share reconcile on sign-in and start (T11) | API: draft #196 (Huy or Tuấn Anh), `GET /v1/shares?owner=me&active=true` lists the caller's `ACTIVE`, unexpired shares. App: draft #201 (Huy): a saved share the server does not list is dropped without Stop or re-create; a running server share is adopted (Stop bar) so it can be stopped; offline keeps the saved share | API #196; app #164 → #188 → #189 → #190 → #201 | T11 |
| #21 | Repeated location updates during a share | Draft #197 (Huy): while a share is active and the app is in the **foreground**, a fresh fix every 30 s; skips a tick with no new fix, backs off to 60 and 90 s on failures, stops on Stop, expiry or `410`; nothing is queued. The Stop bar says "Updates only while FamilyConnect is open". Nothing is sent in the background <!-- PENDING: background sharing F24 stays future work, not scheduled (skeleton #198 closed; W5-N3, Ngọc Anh, records it) --> | #164 → #188 → #189 → #190 → #197 | Flow B step 2, T06 step 4 |
| #54 | Update-required screen | API `MinAppVersionGuard` on `main`. App: draft #194 (Ngọc Anh can take it over): on `426 APP_UPDATE_REQUIRED` a blocking "Update required" screen with the minimum version, Update and "View saved data"; the latter shows the app again under a banner | #194 | Section 1.1 step 6 (staging only) |
| #43 | Inbox rows and hints for joins and moments | Draft #202 (Văn Bảo, on #166, merges the invite, revocation, moments and check-in stacks): `MEMBER_JOINED` to every other active member on a claim (keyed by the membership: a replay or a rejoin of the same family adds nothing), `moment.created` hint to the family room, `COMMENT_ADDED` to the moment author only; reactions notify nobody | API integration (#166 → #202) | Flow A step 3, T08 step 3 (optional) |
| — | Demo seed (`seed:demo`, [demo-seed.md](demo-seed.md)) | In review (#153); it creates accounts, families and a share, not chat or notifications | #153 | Section 1.2 |
| — | Server-side share expiry | On `main` (#97) | — | T15, Flow E |

### PR chains per test and flow

"Runnable" means every step runs on the phones once these PRs are merged and deployed; steps that stay blocked are named.

| Test | Runnable once these merge | Still blocked |
|---|---|---|
| T01 | #119; API #168 → #169 → #170; app #164 → #188 and #172 → #179 | — |
| T02 | #164 → #188 → #189; step 5: → #190; a marker that stays fresh: → #190 → #197 | — |
| T03 | #164 → #188 → #189; #117 → #156 | — |
| T04 | #164 → #188 → #189 → #190 → #201 (includes #191, stops the share on revoke); step 4: App chat and #167 → #180 | — (with #191 alone the share is not stopped: write it in Notes) |
| T05 | Offline app (App chat → #167 → #181 → #183 → #184 → #193) on phone A; #164 → #188 → #189 on phone A for the share and #164 on phone B | Feed offline: moments not cached (step 2, feed part) |
| T06 | Offline app (#167 → #181 → #183 → #184); API chat; step 4: #164 → #188 → #189 → #190 → #197 on phone A | — |
| T07 | API chat → #173 → #174 → #175; app #167 → #180 → #182 | — |
| T08 | API #165 → #176 → #177 → #178; app #167 → #180; the `COMMENT_ADDED` inbox row: API integration (#202) | — |
| T09 | API chat; App chat → #167 → #192 | — |
| T10 | API chat → #165 → #166 → #171; step 1 on phone A: #164 → #188 → #195; Offline app #181 for the cache purge on phone B | — (without #195, step 1 from the laptop) |
| T11 | API #196; app #164 → #188 → #189 → #190 → #201 | — (with #189 alone, step 3's `/v1/shares` call and step 4 are blocked: no reconcile) |
| T12 | `main` (laptop) | — |
| T13 | API chat (#122); App chat for step 4 | — |
| T14 | #164; the seeded share (#153) | — |
| T15 | #164 → #188 → #189 (5-minute share via Custom end time) | — |
| Flow A | as T01; step 1 inbox row: API integration (#202); step 4: #199 and #179 → #200 | — (step 4 needs a host whose `assetlinks.json` lists the build's signing key) |
| Flow B | #164 → #188 → #189 → #190 → #197 | — (background updates are future work, F24) |
| Flow C | API #165 → #176 → #177 → #178 → #185; app #167 → #180 → #182 → #187 | — |
| Flow D | API chat; Offline app (#167 → #181 → #183 → #184 → #193); step 2: #171, and #188 → #195 for the removal on phone A | — (without #195, the removal from the laptop) |
| Flow E | #164; the seeded share (#153) | — |

A step run from the laptop instead of the phone counts as `pass` only for its server-side check; write "API only, screen not built" in Notes.

## 1. Preparation (about 20 minutes)

### 1.1 Devices and build

| | Phone A | Phone B |
|---|---|---|
| Signed in as | Owner A | Member A |
| Role in §12.1 | "A": shares, posts, goes offline | "B": views, comments, gets removed |
| Needs | Location on, can toggle Wi-Fi and mobile data | Google Play services (the QR scanner downloads its module at install; no camera permission is asked) |

1. Install the same build on both phones: the debug APK built from `main` (with the merged stacks of the table above) for #61, the release APK `v1.0.0` for #64. Write down its `versionName` and the commit or tag.
2. Point both phones at the server: staging for #61 (`API_BASE_URL` of the build), production for #64.
3. Check that the API answers: open `<api>/health` in the phone browser. You should see `{"status":"ok"}`.
4. Turn off battery optimisation for the app on phone A, so the OS does not stop it in the middle of a test. Undo this for T15.
5. Set both phones to automatic time. Freshness is computed against the server clock.
6. Staging only, optional (needs #54, draft #194): set `MIN_SUPPORTED_APP_VERSION=9.0.0` on the staging API and restart it. Open the app on phone B. → A blocking "Update required" screen with the minimum version and an Update button. Tap "View saved data". → The app is back under a banner, and screens keep what they showed. Screenshot `<run>_SEC15_B.png`. Reset the variable and restart before any other step. Never do this on production.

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

A share started from the app sends one fix at start (#189), then a fresh fix every 30 s **only while the app is in the foreground** (#197). Keep phone A's app on screen during steps that need a fresh marker; once it leaves the foreground, the marker turns `STALE` two minutes after the last upload. On a build without #197, the marker is `FRESH` for 2 minutes after the start, then `STALE`, until a new share.

---

## 2. Tests T01–T15

### T01: Owner A creates a family, B joins through the QR

**Needs:** #18 (create family: draft #188), #19 (claim: draft #168 → #169 → #170; typed code #172; QR invite and scan #179), #16 (register in the app). If the scanner is unavailable on a phone (Play services module not downloaded), do steps 4–6 by typing the code on New connection → Join a family; the app accepts lowercase, spaces and hyphens.
**Start:** phone A signed in as Owner A. Phone B signed out.

1. Phone B: register a new account `t01-<ddmm>@demo.familyconnect.test`. → Signed in, no family yet.
2. Phone A: Messages → + → Create group, name it `T01 Family`, Create. → The members screen shows Owner A as Owner. Screenshot `s2_A`.
3. Phone A: New connection → Invite with QR. → QR, the code as `XXXX-XXXX-XXXX-XXXX` and a `m:ss` countdown from about 15:00. Screenshot `s3_A`. (#179 invites to Owner A's newest-joined family, which is `T01 Family`.)
4. Phone B: New connection → Join a family → Scan QR code, scan phone A's screen. → It joins at once (no confirm screen): toast "You're in T01 Family", then the map. Scanning any other QR (a web link) shows a toast and joins nothing. Phone A's member list shows the new account after a refresh. Screenshots `s4_A`, `s4_B`.
5. Replay: phone B scans the same QR (or types the code) again. → Succeeds as "already a member" (`200`), and phone A's list still has one membership for it. Then sign phone B in as Member A2 and use the same code. → "This code is invalid or has expired. Ask the family owner for a new one." (`410 INVITE_UNAVAILABLE`), no new member. Screenshot `s5_B`.
6. Expired code: create an invite, wait until it expires (or use one from an earlier day), then join with it on phone B. → The same "invalid or has expired" message, no new membership. Screenshot `s6_B`.
7. Revoked code (laptop, needs #170): create an invite as Owner A, note its `id`, then `call $OWNER -X DELETE $API/v1/families/$FAMILY_A/invites/<id>`. → `HTTP 204`. Claim it: `call $MEMBER -X POST $API/v1/invites/claim -H 'content-type: application/json' -d '{"token":"<code>"}'` → `HTTP 410`. Save as `T01_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T02: A shares a location, B opens the map

**Needs:** #21 (draft #189), #22 (draft #164), #23 for step 5 (draft #190).
**Start:** phone A = Owner A, phone B = Member A, both in Family A, location on for phone A.

1. Phone A: if the app shows the seeded share as active, tap Stop Sharing first.
2. Phone A: tap the location button on the map and allow location (the share screen does not ask). Then Share Location, Everyone, 30 min, Share. → The bar "Sharing your location until HH:mm · Stop" on the map. Screenshot `s2_A`. Keep phone A's app on screen (#197 sends a fix every 30 s only in the foreground); without #197, do step 3 within 2 minutes.
3. Phone B: open the map, refresh. → Owner A's marker with "updated X ago" and accuracy. Screenshot `s3_B`.
4. Only permitted data: run `call $OUTSIDER $API/v1/families/$FAMILY_A/locations`. → `HTTP 404`. Save as `T02_api.txt`.
5. Recipients (needs #190): Stop, then open Share Location (the editor is back), pick Member A2 only, Share. Phone B refreshes. → No marker for Owner A on phone B. Screenshot `s5_B`. While a share is running, opening Share Location shows the current share ("Stop sharing", "Stop and start new") instead of a second one.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T03: A taps Stop Sharing

**Needs:** #21 (draft #189).
**Start:** after T02 (phone A is sharing with the family).

1. Phone A: tap Stop on the map's sharing bar. → The bar disappears. Screenshot `s1_A`.
2. Phone B: open the Family sheet (or wait up to 30 s; #164 has no pull-to-refresh). → Owner A shows "Sharing off", with no marker. Screenshot `s2_B`.
3. Server check: `call $MEMBER $API/v1/families/$FAMILY_A/locations`. → Owner A has no position, or is missing from `members`. Save as `T03_api.txt`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T04: A revokes location permission

**Needs:** #50 (draft #191; stop on revoke: draft #201). Chat (#27) and Moments (#34, draft #180) for step 4.
**Start:** phone A has location on (blue dot on the map) and is sharing.

1. Phone A: Android Settings → Apps → FamilyConnect → Permissions → Location → Don't allow. Return to the app.
2. Phone A: → No crash. The banner "Location access was turned off" with a button to the app's settings; the blue dot is gone; no new fixes go out. With #201 the share is stopped too: a warning toast explains why, the sharing bar goes, and the share does not come back when the permission is restored. Screenshot `s2_A`. On a build with #191 but not #201 the share is **not** stopped: write it in Notes.
3. Phone B: refresh. → With #201, Owner A shows "Sharing off" with no marker. Without #201, after 2 minutes the marker is `STALE`, never live. Screenshot `s3_B`. Optional: repeat with Location off in Quick Settings instead of the revoke (same result), and with airplane mode (the share is kept).
4. Phone A: send a chat message and open the Moments feed. → Both work. Screenshot `s4_A`.
5. Phone A: give the permission back (Allow only while using the app) and return. → The blue dot comes back without a tap. Optional: Precise → Approximate shows "Only approximate location"; Location off in Quick Settings with the map open shows a banner and resumes when on.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T05: A loses the network for 5 minutes

**Needs:** #38, #39, #40, #41 (offline app drafts #181 → #183 → #184 → #193).
**Start:** phone A is sharing. Phone B is on the map. Start a screen recording on phone B (`T05_B.mp4`).

1. Phone A: turn off Wi-Fi and mobile data. Keep location on. Note the time.
2. Phone A: open Messages and the family chat. → Cached messages, with the banner "Offline — showing saved data" (and " · updated N min ago" once the saved chat is over 2 minutes old). Type a draft, swipe the app away, reopen the chat. → The draft is back. Screenshot `s2_A`. The feed is not cached and has no banner on this stack: write "feed not cached" in Notes. <!-- PENDING: moments cache and the feed banner (rest of #38 and #41, Huy), no PR -->
3. Phone B: after 2 minutes, refresh. → Owner A shows "updated X min ago" or `STALE`, never live. Screenshot `s3_B`.
4. Wait until 5 minutes have passed. Phone B: refresh. → Still `STALE`, and the age has grown. Screenshot `s4_B`. Stop the recording.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T06: A restores the network

**Needs:** #39 (outbox with WorkManager retry), #27 (chat).
**Start:** directly after T05, phone A still offline. Start a screen recording on phone A (`T06_A.mp4`).

1. Phone A, still without network: send 2 chat messages, `T06 one` and `T06 two`. → Both show "Sending…". Optional: swipe the app away; the rows stay in the Room outbox. Screenshot `s1_A`.
2. Phone A: turn Wi-Fi or mobile data back on. → WorkManager sends both (backoff starts at 15 s, so allow about a minute); the chips go away. Stop the recording.
3. Phone B: open the chat. → Each message appears exactly once, in order. Screenshot `s3_B`.
4. Phone A: keep the app in the foreground with the share from T05 still active (needs #197). Phone B: refresh within 2 minutes of the network coming back. → Owner A is `FRESH` again (the loop backs off to at most 90 s while offline, so the next fix goes out within 90 s), and no burst of old samples arrives: the marker jumps to the current point. Screenshot `s4_B`. Without #197, write "blocked: #197" in Notes.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T07: A checks in manually

**Needs:** #44 (saved places, draft #173), #45 (check-in, draft #174; timeline, draft #175); the screens are draft #182 (Tuấn Anh).
**Start:** phone A has a SHARED saved place "Demo School" at a public spot. A check-in at a PRIVATE place is visible to its creator only and notifies nobody.

**Laptop fallback if #182 is not merged** (counts for the server side only):

```bash
PLACE=$(call $OWNER -X POST $API/v1/families/$FAMILY_A/places -H 'content-type: application/json' \
  -d "{\"requestId\":\"$(uuidgen)\",\"name\":\"Demo School\",\"lat\":10.7769,\"lon\":106.7009,\"visibility\":\"SHARED\"}" | head -1 | jq -r .id)
call $OWNER -X POST $API/v1/families/$FAMILY_A/checkins -H 'content-type: application/json' \
  -d "{\"requestId\":\"$(uuidgen)\",\"placeId\":\"$PLACE\",\"type\":\"IN\"}"   # → 201, source MANUAL, verification UNVERIFIED (no fix sent)
call $MEMBER "$API/v1/families/$FAMILY_A/checkins?limit=5"                     # → the IN event with placeName, MANUAL, UNVERIFIED
```

The server says `VERIFIED` only when a `fix` is sent that is within 150 m of the place, accurate to 50 m or better and at most 2 minutes old. A second `IN` at the same place gets `409 ALREADY_CHECKED_IN`; `OUT` without an open `IN` gets `409 NOT_CHECKED_IN`. Save as `T07_api.txt`.

0. Phone A: Home → map-pin button → Places → Add: name "Demo School", type the latitude and longitude (or "Use my current location" if location is allowed), Shared. → Listed.
1. Phone A: Check in on "Demo School". → The result shows `MANUAL` and `VERIFIED` or `UNVERIFIED`. Screenshot `s1_A`. A second Check in gets an explanation (`ALREADY_CHECKED_IN`), not a second event.
2. Phone B: open the timeline (or the inbox notification). → The event shows `MANUAL` and `UNVERIFIED` (or `VERIFIED` if phone A sent a fix within 150 m, accurate to 50 m and under 2 minutes old). Screenshot `s2_B`.
3. Phone A: Check out. Phone B: refresh. → A check-out event is shown. Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T08: A posts a photo and a place tag, B comments

**Needs:** #32 (photo storage), #33 (post), #34 (feed), #35 (comments): API drafts #165 → #176 → #177 → #178, app draft #180.

1. Phone A: new moment, a test photo from the Photo Picker, caption `T08`, type the place "Demo Park". Post. → The post is in the feed. Screenshot `s1_A`.
2. Phone B: open the feed. → The same photo, caption and place. Comment `T08 comment`. Screenshot `s2_B`.
3. Phone A: open the post (pull to refresh the feed first). → The comment from Member A is shown. Screenshot `s3_A`. With #202, Owner A (the author) also has one `COMMENT_ADDED` inbox row; Member A gets none for their own comment.
4. Outsider: run `call $OUTSIDER "$API/v1/families/$FAMILY_A/moments"` and `call $OUTSIDER $API/v1/media/<mediaId of the T08 photo>`. → `HTTP 404` each, with the same body as for a random id. The same photo with no token: `curl -s -o /dev/null -w '%{http_code}\n' $API/v1/media/<mediaId>` → `401`. Save as `T08_api.txt`. (Routes from drafts #165, #176, #177; there is no public photo URL.)

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T09: A sends coordinates in the chat

**Needs:** #42 (location in chat; send button draft #192), #27. The server side is already tested (`chat-message-types.e2e-spec.ts`, #150): the snapshot is stored once, never updated, and a changed resend gets `409`. If #192 is not merged, send the snapshot from the laptop as in T13 with `"type":"LOCATION","location":{"lat":10.7746,"lon":106.6925,"accuracy":15,"capturedAt":"<now, ISO>"}`, then do steps 2–3 on phone B, and note it in the result.

1. Phone A: in the family chat, tap the map-pin button, allow location if asked, check the preview (coordinates, accuracy, time) and tap Send. → A location bubble with its capture time. Screenshot `s1_A`.
2. Phone B: tap the bubble. → The family map opens centered on that point with the "Shared location" label. Screenshot `s2_B`.
3. Wait 2 minutes and move phone A a little. Phone B: reopen the snapshot. → Same point. The snapshot does not follow phone A. Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T10: B is removed from the family

**Needs:** #30 (remove member API: draft #171; members screen: draft #195), #38 (cache purge on `404`: draft #181). Run this last, or re-run the seed afterwards. Without #195, do step 1 from the laptop: `call $OWNER -X DELETE $API/v1/families/$FAMILY_A/members/<Member A userId>` → `HTTP 204`.
**Start:** phone B signed in as Member A, the map and chat have loaded once.

1. Phone A: Family → members → Remove on Member A, confirm. → The list reloads and Member A is gone. Screenshot `s1_A`. Optional before this step: "Leave family" as Owner A with other members shows "Choose a new owner first" and sends nothing.
2. Laptop: `call $MEMBER $API/v1/families/$FAMILY_A/members` and `call $MEMBER $API/v1/families/$FAMILY_A/locations`. → Both return `HTTP 404`. If Member A was sharing, `call $OWNER $API/v1/families/$FAMILY_A/locations` no longer shows a position for them (their share is `STOPPED` in the same transaction, #171). Save as `T10_api.txt`.
3. Phone B: reopen the app and open Messages and the map. → Family A's chat and map are gone or show "no longer a member"; with #181 the `404` on members deletes that family's cached members, chats, messages and cursors, and with #195 the members screen drops that family's local data and returns to the map with a toast. Screenshot `s3_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### T11: B signs in on another device

**Needs:** #21 (draft #189); reconcile: API draft #196, app draft #201. Uses phone A as the "other device" for Member A.
**Start:** phone B (Member A) had a share and stopped it, or let it expire.

1. Phone B: start sharing for 5 minutes, then Stop Sharing.
2. Phone A: sign out (Settings; this also stops any share of Owner A's), then sign in as Member A. → No sharing bar; nothing starts sharing by itself. A share saved by Owner A on this phone is dropped without a stop call. Screenshot `s2_A`.
3. Laptop: `call $OWNER $API/v1/families/$FAMILY_A/locations` → Member A is not sharing. `call $MEMBER "$API/v1/shares?owner=me&active=true"` → `{"shares":[]}`. Save as `T11_api.txt`.
4. Reconcile, the other way round (needs #196, #201): phone B (Member A) starts sharing for 15 minutes. Phone A, still signed in as Member A: swipe the app away and reopen it (restore runs on app start and on sign-in). → The Stop bar shows phone B's share (adopted from the server). Tap Stop on phone A. Phone B: swipe the app away and reopen it. → Its Stop bar is gone and it does not start a new share. Screenshots `s4_A`, `s4_B`.
5. Phone A: sign back in as Owner A.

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

**Needs:** #21 (draft #189), #22 (draft #164). The server-side expiry is on `main`.
**Start:** turn battery optimisation back on for phone A. Start a screen recording on phone B (`T15_B.mp4`).

1. Phone A: share with the family for **5 minutes** (Share Location → Custom, end time now + 5 min).
2. Phone B: refresh. → Owner A is fresh.
3. Phone A: Settings → Apps → FamilyConnect → Force stop. Note the time.
4. Phone B: refresh after 2 minutes. → `STALE` with "updated X min ago". No claim that A is live or still there. Screenshot `s4_B`.
5. After the 5 minutes are up, phone B refreshes. → Owner A is not sharing (the session expired on the server). Screenshot `s5_B`. Stop the recording. Reopen the app on phone A: no sharing bar (a saved share past its expiry is dropped on restore).

| Result | Evidence | Issue |
|---|---|---|
| | | |

---

## 3. Flows A–E

Each flow reuses test steps above, so run it right after those tests and list only the extra steps.

### Flow A: Create a family and join with a code

**Needs:** #18, #19 (drafts #168 → #169 → #170, #164 → #188, #172 → #179).

1. T01 steps 1–4 (QR join). Phone B is in the family. Phone A sees the new member, after a refresh or a realtime hint (#28).
2. Join by typing the code instead of scanning (New connection → Join a family, type the code shown under phone A's QR). Use a fresh invite and phone B with another new account. → Joined. Screenshot `FA_s2_B`.
3. T01 steps 5–6 (replay and expiry). → The same member's replay succeeds with no duplicate member; another account and an expired code get "invalid or has expired". With #202, phone A's inbox has one "joined" row per new member, and the replay adds none.
4. Invite link (needs #199, #200; the host's `assetlinks.json` must list the build's signing key, so check `curl -s $API/.well-known/assetlinks.json` first). Phone B: open phone A's QR with the system camera instead of the app. → FamilyConnect opens on the Join screen with the code prefilled; nothing is joined until Join is tapped. Without the app, or if the link opens in the browser, the `/join` page shows the code in groups of four and "Open in FamilyConnect". Screenshot `FA_s4_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow B: Share, view the map, stop

**Needs:** #21, #22 (drafts #164 → #188 → #189; step 2: → #190 → #197).

1. T02 steps 2–3.
2. Phone A: keep the app on screen and walk about 100 m in a public place. Phone B: watch the map (it refreshes every 30 s). → Owner A's marker moves about every 30 s and stays `FRESH`. Then press Home on phone A for 3 minutes. → Phone B shows `STALE` two minutes after the last upload (nothing is sent in the background). Reopen the app on phone A. → A fix is sent at once. Screenshots `FB_s2_B`. Without #197, write "blocked: #197" and skip.
3. T03 steps 1–3.
4. Offline stop (#189; the outbox does not carry Stop): start sharing, turn on airplane mode on phone A, tap Stop. → The stop fails and the bar stays, so the user can tap again; uploads fail while offline. Turn the network back on and tap Stop. With #197, one more fix may reach the server before this tap, since the share is still active on the phone. → The bar goes; phone B sees "Sharing off" after a refresh. Screenshot `FB_s4_B`.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow C: Post a moment with an attached place

**Needs:** #33, #34, #35, #36 (API drafts #165 → #176 → #177 → #178 → #185; app #180 → #182 → #187).

1. T08 steps 1–3.
2. Phone B: tap a reaction chip on the post (tap it again to remove, another chip to change). Phone A refreshes the feed and sees the count. Screenshot `FC_s2_A`.
3. Phone A: post a second moment with **no** location. → The post shows no place, and its detail shows no coordinates. Screenshot `FC_s3_A`.
4. Phone A: tap Post twice quickly on a third moment. → One post in the feed (idempotency key).

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow D: Chat while offline

**Needs:** #27, #39, #40 (offline app drafts #181 → #183 → #184 → #193); step 2 also #171, and #195 to remove from phone A.

1. T06 steps 1–3 (queued, then sent once).
2. Failure without endless retry: phone B (Member A) turns on airplane mode and queues `FD after removal`. Phone A removes Member A (T10 step 1). Phone B turns off airplane mode. → The message ends with a failed chip and its reason (a `404` is final in #183), Retry and Discard, and no retry loop. Screenshot `FD_s2_B`. Do this only as part of T10, at the end of the run.

| Result | Evidence | Issue |
|---|---|---|
| | | |

### Flow E: Stale location / no signal

**Needs:** #22 (draft #164).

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
