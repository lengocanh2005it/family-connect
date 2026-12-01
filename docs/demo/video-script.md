# Demo video script (W5-B3)

Draft by Văn Bảo, 1 Dec 2026. Refs #68.

Sources: the 10 demo steps in [14-demo-and-defense.md](../srs/14-demo-and-defense.md), flows A–E in
[05-e2e-flows.md](../srs/05-e2e-flows.md), and the principles in [01-overview.md](../srs/01-overview.md).
Recording: Huy (`W5-H2`). Context and OS-limits captures and final edit: Tuấn Anh (`W5-T5`).
Recorded on `v1.0.0` against the production server by Wed 23/12.

**Target length: 8:00 or less.** The SRS gives no length, so this is a proposal; the team must
confirm it before recording. The step timings below add up to 7:45 and leave 15 seconds for titles.

## Conventions

- **Phone A** is Alice, the Family Owner. **Phone B** is Bình, a member. **Phone C** (or a third
  account on B) is an outsider used only in step 10.
- **Shot** names what the viewer sees: `A`, `B`, `A | B` (both phones side by side), `SC` (screen
  capture of a laptop or an emulator), `OVL` (text overlay added in the edit).
- **EN** is the voice-over or English subtitle. **VI** is the Vietnamese subtitle. Keep each subtitle
  line under about 42 characters per line on screen; the edit may split them.
- **Status** says whether the feature was on `main` on 1 Dec 2026 (drafts listed as of the refresh
  on 1 Dec 2026, up to #202), in an open pull request
  (*in review: #N*, a status note: the code exists and CI is green), in a draft pull request
  (*(draft: #N, owner X)*: the code exists, but the owner may still change or close it, and it
  must be merged and deployed before the recording), or not built. Every
  `<!-- PENDING: … -->` marker names the screen or run it still waits for and who owns it, and
  must be checked on `v1.0.0`. If a feature is cut (work plan Section 8), use the fallback given and remove the claim
  from the narration. Never narrate a feature that is not in the build.

## Status of the features the video needs (1 Dec 2026)

| Step | Feature | Backend | Android |
|---|---|---|---|
| 1 | Create family, QR invite | Create family, create invite: on `main`. Claim `POST /v1/invites/claim` (one locked transaction, `410 INVITE_UNAVAILABLE` for an unknown, expired, used or revoked code, replay by a member returns `200`) and Owner revoke *(draft: #168, #169, #170, owner Ngọc Anh)* | Create family calls `POST /v1/families` with one `requestId` per create, then opens the members screen with the caller as Owner *(draft: #188 on #164, owner Ngọc Anh)*. Owner's "Invite with QR" shows the QR (`https://<host>/join#<code>`), the typed code and a `m:ss` countdown from the 900 s default, renews itself up to 3 times; "Join a family" scans it with the Google code scanner (no camera permission) or takes the typed code, and rejects any other QR on the phone *(draft: #179 on #172, owner Ngọc Anh)* |
| 1 | Invite link | `GET /join` landing page (reads the code from the URL fragment, which never reaches the server; shows it and offers "Open in FamilyConnect") and `/.well-known/assetlinks.json` from env *(draft: #199, owner Ngọc Anh)*. The invite preview with the family name (`W3-N5`) is not built <!-- PENDING: invite preview POST /invites/preview W3-N5 (Ngọc Anh), no PR --> | Verified `https://<host>/join` App Link and `familyconnect://join?code=` open the Join screen with the code **prefilled**; nothing is claimed until Join is tapped, and a link opened while signed out lands there after login *(draft: #200 on #179, owner Ngọc Anh)*. Verification needs the release fingerprint in `assetlinks.json` (`W4-N4`). The video keeps the in-app scanner <!-- PENDING: App Link verification on a device with the release fingerprint (W4-N4, Ngọc Anh) --> |
| 2 | Share location, see marker | Shares, upload, family locations: on `main` | Map reads `GET /v1/families/{id}/locations` every 30 s while visible, badge from the server's `freshness` *(draft: #164, owner Huy)*. Share takes **one** fix (20 s timeout), then `POST /v1/shares` and one `PUT /v1/shares/{id}/location`, then a new fix every 30 s while the app is in the foreground *(draft: #197 on #190, owner Huy)*; durations 15 min, 30 min (default), 1 hour or a custom time; recipients "Everyone" or picked members *(draft: #189, #190 on #164 → #188, owner Huy with Tuấn Anh)*. The share screen asks for no permission: it must already be granted from the map's location button |
| 3 | Context screen, adaptive interval | Not needed | Settings → Context shows network, permission, Location setting, last fix, battery, my own share state and latency *(draft: #186 on #164, owner Tuấn Anh)*. The interval row comes from `FixedUpdatePolicy`: always 30 s. While a share is active and the app is in the foreground, `ShareUpdateLoop` sends a fresh fix every 30 s (backs off to 60 and 90 s on failures, skips a tick with no new fix, stops on Stop, expiry or `410`) *(draft: #197 on #190, owner Huy)*. No adaptive policy, and nothing is sent once the app leaves the foreground (F24 foreground service is future work); cut the adaptive part of step 3 <!-- PENDING: adaptive UpdatePolicy F29 / W3-T7 (Tuấn Anh) and W3-H7 (Huy), research #98-#102, no PR --> |
| 4 | Stop sharing | On `main` (`POST /shares/:id/stop`); replay and id validation fixed *(in review: #156)* | "Sharing your location until HH:mm · Stop" bar on the map for the whole share; Stop calls `POST /v1/shares/{id}/stop` (`204` or `404` ends it locally, a network error keeps the bar). The active share is saved per profile, restored after process death, stopped on sign-out, and a second share cannot start while one is active *(draft: #189, owner Huy)*. B's map (#164) shows "Sharing off" with no marker within about 30 s |
| 5 | Check-in | Saved places, `POST /v1/families/{id}/checkins` and the timeline, source `MANUAL`, `VERIFIED` only when the server's check of the fix passes *(draft: #173, #174, #175, owner Tuấn Anh)* | Places screen (map-pin button on Home): add a place with typed coordinates, Private or Shared; Check in / Check out sends the current fix only if location is already allowed; the result and the timeline show the server's `MANUAL` and `VERIFIED`/`UNVERIFIED` labels *(draft: #182 on #180, owner Tuấn Anh)* |
| 6 | Moments, reactions, comments | Private photo storage *(draft: #165, owner Tuấn Anh)*; post, feed, edit, delete and comments *(draft: #176, #177, #178, owner Tuấn Anh)*; reactions `PUT`/`DELETE /v1/moments/{id}/reaction`, five types, one per member *(draft: #185, owner Huy)* | Feed with cursor paging, post with 1-10 photos from the Photo Picker and an optional **typed** place label, detail with comments (add, edit, delete own) *(draft: #180, owners Huy for post, Tuấn Anh for feed, Ngọc Anh for comments)*; reaction bar on feed cards and detail *(draft: #187, owner Ngọc Anh)* |
| 7 | Group chat, location snapshot | Chat, history, DMs, hints, inbox and location messages *(in review: #122-#150)* | Messages tab, group and DM thread, realtime refresh, location bubble *(in review: #130-#162)*. Map-pin button in the composer takes one fix, shows a preview, sends only on Send; tapping a location card centers the map on it *(draft: #192 on #167, owner Tuấn Anh)* |
| 8 | Offline outbox, stale marker, no duplicates | Idempotency keys for shares, samples, families and messages (*in review: #122* for chat); freshness `STALE` after 2 minutes on `main` | Room cache *(draft: #181)*, chat outbox with WorkManager retry and the same `clientMessageId` *(draft: #183)*, offline banner and "Sending…" / "Not sent" chips on the chat screens *(draft: #184)*, message drafts *(draft: #193)*, all owner Huy, stacked #167 → #181 → #183 → #184 → #193. Only chat uses the outbox; posts and check-ins retry with the same `requestId` from the screen |
| 9 | GPS permission revoked | Not needed | Revoke, downgrade to approximate, Location off or airplane mode: the map stops (or keeps, with a hint) its own fix, shows a banner that links to the right settings screen, and resumes by itself when the cause is fixed *(draft: #191 on #164, owner Huy)*. A revoke or Location off also stops an active share (`POST /v1/shares/{id}/stop`, retried if offline) and shows a toast *(draft: #201 on #190, owner Huy)* |
| 10 | Outsider gets 404 | On `main`, covered by e2e tests and the route security suite *(in review: #114)* | Not needed |

---

## Script

### 0. Opening (0:00–0:20, 20 s)

- **Shot:** `OVL` title card "FamilyConnect — Mobile & Pervasive Computing", then `A | B` on the home
  screen.
- **EN:** "FamilyConnect is a private space for a family: shared location only when you choose,
  moments, and chat. It is not a parental control app. Two phones, two family members, ten steps."
- **VI:** "FamilyConnect là không gian riêng cho gia đình: chia sẻ vị trí khi bạn chọn, khoảnh khắc
  và trò chuyện. Đây không phải ứng dụng giám sát con cái. Hai điện thoại, hai thành viên, mười bước."

### 1. Onboarding (0:20–1:10, 50 s)

- **Shot:** `A` creates the family "Gia đình Demo" (Messages → + → Create group) and lands on the
  members screen as Owner. `A` opens New connection → Invite with QR (show the countdown). Cut to `B`:
  New connection → Join a family → Scan QR code; the toast "You're in Gia đình Demo." Cut to `A | B`:
  both see two members in the Family sheet.
- **EN:** "Alice creates a family and makes a one-time invite. The code expires in fifteen minutes,
  and the server stores only its hash. Bình scans it and joins the family."
- **VI:** "Alice tạo gia đình và tạo mã mời dùng một lần. Mã hết hạn sau mười lăm phút, máy chủ chỉ
  lưu bản băm. Bình quét mã và tham gia gia đình."
- **Status:** the claim API is drafted *(draft: #168, #169, #170, owner Ngọc Anh)*: the code is
  single-use, a replay by the same member returns `200` without a second membership, and five
  concurrent claims give exactly one join. Create family *(draft: #188, owner Ngọc Anh)* and QR
  invite and scan *(draft: #179 on #172, owner Ngọc Anh)* are drafted. The QR holds
  `https://<host>/join#<code>`; the scanner accepts only that shape on the configured host and sends
  nothing to the server for any other QR. The scan joins at once: there is no confirm screen with the
  family name before the claim, so the narration does not say "checks the family name". The Owner's
  newest family is the one invited to. Scanning the same QR again shows "invalid or expired". If the
  scanner is missing on `v1.0.0` (Play services module not downloaded), show B typing the code and
  change "scans it" to "types the code". Opening the QR with the system camera is drafted
  *(draft: #199 landing page, #200 App Link on #179, owner Ngọc Anh)*: the link opens the Join screen
  with the code prefilled, and Bình still taps Join. Keep the in-app scanner for the recording and do
  not mention links unless both PRs are merged and App Link verification was checked on `v1.0.0`.

### 2. Location (1:10–1:55, 45 s)

- **Shot:** `A` taps the location button on the map, the Android permission dialog appears, Alice
  picks "While using the app". `A` taps Share Location, keeps "Everyone" and 30 min (the default),
  taps Share; the bar "Sharing your location until HH:mm · Stop" appears. `B` shows Alice's marker
  (at most 30 s later); zoom on the label with time and accuracy.
- **EN:** "Sharing is off by default. Android asks for location permission only when Alice uses
  location, and Alice turns sharing on herself, for thirty minutes. On Bình's phone, Alice's marker shows when it was captured and how
  accurate it is."
- **VI:** "Chia sẻ vị trí mặc định là tắt. Android chỉ hỏi quyền khi Alice dùng vị trí, và Alice tự
  bật chia sẻ trong ba mươi phút. Trên máy Bình, điểm của Alice hiển thị thời điểm ghi nhận và độ chính xác."

### 3. Context (1:55–2:45, 50 s)

- **Shot:** `A | B` while A's location changes; B's marker moves. Then `A` on the Context screen:
  the update interval grows when A stops moving. `OVL` label "Simulated GPS (technical demo)" whenever
  a mock location is used.
- **EN:** "As Alice moves, Bình sees the update. When she stops, the Context screen shows the app
  sending less often, up to ninety seconds, to save battery. Ninety seconds keeps the location
  fresh, because fresh means received in the last two minutes."
- **VI:** "Khi Alice di chuyển, Bình thấy vị trí cập nhật. Khi cô ấy dừng lại, màn hình Ngữ cảnh cho
  thấy ứng dụng gửi thưa hơn, tối đa chín mươi giây, để tiết kiệm pin. Chín mươi giây vẫn giữ vị trí
  còn mới, vì mới nghĩa là nhận được trong hai phút gần nhất."
- **Status:** the Context screen is drafted *(draft: #186 on #164, owner Tuấn Anh)*: Settings →
  Context shows network (live), permission, the Location setting (live), last fix accuracy and age,
  battery, Alice's own share state and the latency of her own last sample only, and "Copy log" with
  no coordinates or names. Its interval row is `FixedUpdatePolicy`: always 30 s. Repeated sending is
  drafted *(draft: #197 on #190, owner Huy)*: while the share is active and FamilyConnect is on
  screen, it sends a fresh fix every 30 s, so B's marker moves (B's map refreshes every 30 s, so
  allow up to a minute). It stops when A leaves the app; the Stop bar says "Updates only while
  FamilyConnect is open". The adaptive policy (F29) is not built, so the interval never grows.
  Fallback: `A | B` with B's marker moving, then `A` on the Context screen, and replace the
  narration with "While Alice's app is open, it sends a new location every thirty seconds, and
  Bình's map follows. The Context screen shows what the app knows right now: the network, the
  permission, how accurate and how old the last fix is, and how long the server took to receive
  it." / "Khi ứng dụng của Alice đang mở, nó gửi vị trí mới mỗi ba mươi giây, và bản đồ của Bình
  cập nhật theo. Màn hình Ngữ cảnh cho thấy những gì ứng dụng biết lúc này: mạng, quyền truy cập,
  độ chính xác và độ cũ của vị trí gần nhất, và máy chủ mất bao lâu để nhận nó." If #197 is not
  merged on `v1.0.0`, show the Context screen only and drop the first sentence. Never say "sends
  less often" or "in the background".
  <!-- PENDING: adaptive UpdatePolicy F29 / W3-T7 (Tuấn Anh) and W3-H7 (Huy), research #98-#102, no PR --> <!-- PENDING: device check of #197 (marker moves about every 30 s, stops on Home) on v1.0.0 before recording (Huy) -->

### 4. Control (2:45–3:15, 30 s)

- **Shot:** `A` taps Stop Sharing (show that the button is always visible). `B` opens the Family
  sheet (that triggers a refresh; the map also refreshes every 30 s, *draft: #164*); Alice has no
  marker and shows "Sharing off". There is no pull-to-refresh gesture in #164.
- **EN:** "Alice can stop at any time. The server revokes the share, so Bình can no longer read
  her location, not even the last one."
- **VI:** "Alice có thể dừng bất cứ lúc nào. Máy chủ thu hồi phiên chia sẻ, nên Bình không còn đọc
  được vị trí của cô ấy, kể cả vị trí cuối cùng."
- **Status:** drafted *(draft: #189, owner Huy)*: the Stop bar is on the map for the whole share and
  calls `POST /v1/shares/{id}/stop`; a network error keeps the bar so Alice can tap again. Needs the
  stack #164 → #188 → #189 merged.

### 5. Check-in (3:15–3:45, 30 s)

- **Shot:** `A` opens Places (map-pin button on Home), taps Check in on the shared place "Trường
  học"; the result shows `MANUAL` and `VERIFIED` or `UNVERIFIED`. `B` opens the timeline (or the inbox
  notification) and sees the new event.
- **EN:** "Without sharing a live location, Alice can still say where she is. She checks in at
  school, and Bình sees it in the timeline."
- **VI:** "Không cần chia sẻ vị trí liên tục, Alice vẫn có thể báo mình đang ở đâu. Cô ấy check-in
  ở trường, và Bình thấy sự kiện trên dòng thời gian."
- **Status:** the API is drafted *(draft: #173 places, #174 check-in, #175 timeline, owner Tuấn Anh)*.
  The check-in is always `MANUAL`; it is `VERIFIED` only when the submitted fix is within 150 m of
  the place, accurate to 50 m and at most 2 minutes old, otherwise `UNVERIFIED`. The client cannot
  set either. A check-in at a `SHARED` place notifies the other members' inbox; a `PRIVATE` place
  notifies nobody, so use a `SHARED` "Trường học". The narration stays true. The Android screens are
  drafted *(draft: #182 on #180, owner Tuấn Anh)*: places are added with typed coordinates (no map
  picker yet), Check in sends the current fix only if location is already allowed (with no fix the
  server records `UNVERIFIED`), and the timeline pages newest first. Create the place before
  recording. If #182 is not merged on `v1.0.0`, drop the step and give its 30 s to step 8.

### 6. Moments (3:45–4:30, 45 s)

- **Shot:** `A` picks a photo with the Photo Picker, types the place "Trường học", writes a caption,
  posts. `B` opens the feed, taps a reaction chip, opens the moment and comments. `A` opens the
  moment and sees the comment.
- **EN:** "Alice posts a moment with a photo and a place. The place is optional and never added
  automatically. Bình reacts and comments. Photos are private to the family."
- **VI:** "Alice đăng một khoảnh khắc có ảnh và địa điểm. Địa điểm là tùy chọn và không bao giờ được
  tự động thêm vào. Bình thả cảm xúc và bình luận. Ảnh chỉ thành viên gia đình mới xem được."
- **Status:** the API is drafted: private photo storage with EXIF and GPS stripped *(draft: #165,
  owner Tuấn Anh)*, post with photos and an optional place, feed, edit, soft delete and comments
  *(draft: #176, #177, #178, owner Tuấn Anh)*. "Photos are private to the family" is what the code
  does: `GET /v1/media/{id}` streams a moment's photo only to an active member of its family, with
  no public URL, and to nobody once the moment is deleted. Reactions are drafted *(draft: #185 API,
  owner Huy; #187 reaction bar, owner Ngọc Anh)*: five types, one per member, a second tap on my
  reaction removes it. The Android screens are drafted *(draft: #180, owners Huy for post, Tuấn Anh
  for feed, Ngọc Anh for comments)*: 1-10 photos, each re-encoded so EXIF and GPS are dropped, one
  `requestId` per post so a double tap makes one moment, and the place is a typed label, never the
  current location. If #180 or #187 is not merged on `v1.0.0`, drop "reacts and" or the whole step.

### 7. Chat (4:30–5:10, 40 s)

- **Shot:** `B` writes in the family chat. `A` replies, then sends a location snapshot. `B` sees the
  snapshot with its time.
- **EN:** "Bình writes in the family chat. Alice replies and sends her location as a snapshot: one
  point at one time, sent by a tap, never updated afterwards."
- **VI:** "Bình nhắn trong nhóm gia đình. Alice trả lời và gửi vị trí dạng ảnh chụp: một điểm tại một
  thời điểm, gửi bằng một lần chạm, không bao giờ tự cập nhật sau đó."
- **Status:** chat, realtime refresh and the location bubble exist *(in review: API #122-#150, Android
  #130-#162)*. The snapshot is shown with its capture time and accuracy, and the server never updates
  it (T09). The snapshot button is drafted *(draft: #192 on #167, owner Tuấn Anh)*: the map-pin
  button in the composer takes one fix, shows a preview (coordinates, accuracy, time) and sends
  nothing until Send; a preview older than 2 minutes is not sent. B taps the card and the map opens
  centered on it. If #192 is not merged on `v1.0.0`, show only the text exchange and drop the second
  sentence of the narration. Photo in chat
  is drafted *(draft: #166 API, #167 Android, owner Văn Bảo; needs media #165, owner Tuấn Anh)*: a
  `PHOTO` message may reference only a photo the sender uploaded to that family, and only members of
  that conversation can download it. It is not part of the ten steps; show it only if all three are
  merged.

### 8. Failure (5:10–6:10, 60 s)

- **Shot:** `A` turns on airplane mode (show the system toggle). `A` Context screen shows airplane
  mode. `A` opens the chat: the banner "Offline — showing saved data". `A` writes a message: it shows
  "Sending…". `B` shows Alice's marker as "Last seen" with "Updated 3 minutes ago"
  instead of a live position (use a jump cut for the wait, with an `OVL` clock). `A` turns the
  network back on: the message is sent once; `B` sees exactly one copy.
- **EN:** "Now Alice loses the network. Her app keeps working: the message waits in an outbox. Bình
  does not see 'Alice is here now'. He sees how old the last location is. When the network returns,
  the message is sent once. The server uses a key per message, so a retry never creates a duplicate."
- **VI:** "Giờ Alice mất mạng. Ứng dụng vẫn hoạt động: tin nhắn chờ trong hàng đợi. Bình không thấy
  'Alice đang ở đây', mà thấy vị trí cuối cùng đã cũ bao lâu. Khi có mạng lại, tin nhắn được gửi một
  lần. Máy chủ dùng một khóa cho mỗi tin nhắn, nên gửi lại không bao giờ tạo bản trùng."
- **Status:** the server side is built: a retried message is stored once (T13, *in review: #122*) and
  the marker turns `STALE` two minutes after the last upload (on `main`). The app side is drafted,
  owner Huy, stacked #167 → #181 → #183 → #184: Room cache *(draft: #181)*, a chat outbox that keeps
  the message in Room and lets WorkManager send it with the same `clientMessageId` once the network
  is back, also after the app is killed *(draft: #183)*, and the offline banner and delivery chips
  *(draft: #184)*. The Context screen's network row is #186. With repeated updates *(draft: #197,
  owner Huy)*, A keeps taking fixes in airplane mode but each upload fails; a failed sample is
  dropped (latest wins, nothing is queued) and the loop backs off to 90 s. B's marker turns `STALE`
  two minutes after the last upload that arrived, so airplane mode is what causes it. Keep A's app
  in the foreground. When the network returns, the next fix is sent within 90 s. Without #197 the
  share sends one fix only *(draft: #189)* and the marker is stale whether or not A is offline: do
  not imply airplane mode caused it. Fallback if the outbox is not merged: show the failed message
  retried by hand (same key, one copy on B).

### 9. Permission (6:10–6:45, 35 s)

- **Shot:** `SC` or `A`: Android Settings, revoke Location for FamilyConnect. Back in the app: no
  crash, a message explains how to grant it again, chat and feed still open.
- **EN:** "If Alice removes the location permission, the app does not crash. It stops collecting,
  explains how to turn it back on, and chat and moments keep working."
- **VI:** "Nếu Alice gỡ quyền vị trí, ứng dụng không bị lỗi. Nó ngừng thu thập, hướng dẫn cách bật
  lại, còn trò chuyện và khoảnh khắc vẫn hoạt động."
- **Status:** drafted *(draft: #191 on #164, owner Huy)*: after a revoke the map cancels its fix,
  drops the blue dot and shows "Location access was turned off" with a button to the app's settings;
  granting again brings the dot back without a tap. A revoke also stops an active share
  *(draft: #201 on #190, owner Huy)*: the app calls Stop (retried on the next change if offline) and
  shows a toast; it never resumes the share. If a share is running, B sees "Sharing off". If #201 is
  not merged on `v1.0.0`, record this step with no share running, because the share would only go
  `STALE` and end at expiry.

### 10. Security (6:45–7:25, 40 s)

- **Shot:** `SC` of a terminal or Swagger UI. Signed in as Chi, an outsider from another family,
  call `GET /v1/families/{Alice's familyId}/locations`: `404 NOT_FOUND`. Then the same call as Bình:
  `200`. Blur or crop every token. Optionally end on the e2e test run with the outsider tests green.
- **EN:** "Chi belongs to another family. Even with the right ID, the server answers 'not found',
  the same answer as for an ID that does not exist. Every private endpoint has an automated test
  for this."
- **VI:** "Chi thuộc một gia đình khác. Dù có đúng mã, máy chủ vẫn trả lời 'không tìm thấy', giống
  hệt như với một mã không tồn tại. Mọi API riêng tư đều có kiểm thử tự động cho trường hợp này."
- **Status:** backend and tests exist on `main`; every other private route is covered by the route
  security suite *(in review: #114)*.

### 11. Closing (7:25–7:45, 20 s)

- **Shot:** `A | B`, then `OVL` with team names and the repository name.
- **EN:** "FamilyConnect adapts to location, time, accuracy, network and permissions, and it never
  pretends to know more than it does. Thank you."
- **VI:** "FamilyConnect thích ứng với vị trí, thời gian, độ chính xác, mạng và quyền truy cập, và
  không bao giờ giả vờ biết nhiều hơn những gì nó biết. Cảm ơn thầy cô đã theo dõi."

| Part | Length |
|---|---|
| Opening + steps 1–10 + closing | 7:45 |
| Titles and transitions | 0:15 |
| **Total** | **8:00** |

---

## Pre-recording checklist

**Build and server**

- [ ] Both phones run the release APK of `v1.0.0` (the same build as the submission), not a debug build.
- [ ] The app points at the production server over HTTPS. `/health` answers before you start.
- [ ] `MIN_SUPPORTED_APP_VERSION` does not block `v1.0.0` (no "update required" screen; the screen
      itself is drafted, *draft: #194, owner Ngọc Anh*).
- [ ] Each feature marked *(draft: …)* or with a `PENDING` marker above has been checked on
      `v1.0.0`. Strike or rewrite its step and narration if it is not there.
      <!-- PENDING: release-day check on v1.0.0 before recording (Huy W5-H2, Tuấn Anh W5-T5) -->

**Accounts and data**

- [ ] Use only test accounts made for the demo: Alice (`A`), Bình (`B`) and Chi (outsider), with
      `@example.test`-style emails. No real names, phone numbers or personal emails on screen.
- [ ] Chi already belongs to a separate family, so step 10 shows a real cross-family request.
- [ ] Start from a clean state: Alice and Bình are not yet in a family together before step 1.
- [ ] Photos for step 6 are stock or team-made pictures without faces of people who did not consent,
      and without EXIF location.
- [ ] Never show a JWT, refresh token, invite code you keep using, server password, Maps key or
      `.env` file. Blur tokens in step 10. Regenerate any invite shown on screen after recording.

**Location**

- [ ] Use synthetic coordinates only: a mock location app set in Developer options ("Select mock
      location app") or the emulator's extended controls, on a route in a public place (for example
      the university campus). Never record a home address. Label simulated GPS on screen.
- [ ] Prepare named places ("Trường học") at public coordinates before recording step 5.
- [ ] Location permission is reset ("Ask every time" or not granted) so step 2 shows the dialog.

**Devices**

- [ ] Do Not Disturb on, notification shade free of personal notifications, battery above 50%,
      same font size and dark/light theme on both phones.
- [ ] Screen recording on both phones (or scrcpy on a laptop) at the same resolution; clocks visible
      so the edit can line up A and B.
- [ ] Developer options, mock-location banner and USB debugging notices are cropped or explained.

**Network**

- [ ] Both phones on a stable network (mobile data or a hotspot you control). Avoid public Wi-Fi with
      a captive portal.
- [ ] For step 8, airplane mode on A only. Keep B online.
- [ ] Do a full dry run once; if a step fails on camera, re-record that step only.
