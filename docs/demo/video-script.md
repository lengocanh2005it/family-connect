# Demo video script (W5-B3)

Draft by Văn Bảo, 1 Dec 2026; refreshed against `main` (`56e2649d`) on 22 Dec 2026; build references updated on 29 Dec. Refs #68.

Sources: the 10 demo steps in [14-demo-and-defense.md](../srs/14-demo-and-defense.md), flows A–E in
[05-e2e-flows.md](../srs/05-e2e-flows.md), and the principles in [01-overview.md](../srs/01-overview.md).
Recording: Huy (`W5-H2`). Context and OS-limits captures and final edit: Tuấn Anh (`W5-T5`).
The planned recording day was Mon 28/12; no video is linked in #68 as of 29/12. Record on the last release
candidate (`v1.0.0-rc9`, or `v1.0.0` if it is tagged by then) against the production server.

**Target length: 8:00 or less.** The SRS gives no length, so this is a proposal; the team must
confirm it before recording. The step timings below add up to 7:45 and leave 15 seconds for titles.

## Conventions

- **Phone A** is Alice, the Family Owner. **Phone B** is Bình, a member. **Phone C** (or a third
  account on B) is an outsider used only in step 10.
- **Shot** names what the viewer sees: `A`, `B`, `A | B` (both phones side by side), `SC` (screen
  capture of a laptop or an emulator), `OVL` (text overlay added in the edit).
- **EN** is the voice-over or English subtitle. **VI** is the Vietnamese subtitle. Keep each subtitle
  line under about 42 characters per line on screen; the edit may split them.
- **Status** says what `main` does on 22 Dec 2026, with the merged pull request (#N). Every feature
  the ten steps need is merged. A `<!-- PENDING: … -->` marker is kept only for a device check or a
  measurement that is still open, and names its owner and issue. Every step must still be checked on
  the `v1.0.0` release APK. Never narrate a feature that is not in the build.
- The published `v1.0.0` APK has no background sharing (`BACKGROUND_SHARING` was `false` for that build), so
  the "Keep sharing when I leave the app" switch does not appear and A's app must stay on screen
  whenever a share is running.
- Before recording, switch both phones' Family Connect app to **English** first: on the sign-in
  screen, open the language picker and choose **English**. All UI labels quoted below are the
  English ones. (F30 App Language, #402)

## Status of the features the video needs (22 Dec 2026)

| Step | Feature | Backend | Android |
|---|---|---|---|
| 1 | Create family, QR invite | Create family (#94), create invite (#95), claim in one locked transaction (#241), preview with the family name and Owner revoke (#309) | Families → Create Family (#245). Invite to Family shows the QR (the raw 16-character code), the code in groups of four and "Share invite"; Join family → Scan QR code uses the Google code scanner (no camera permission), shows "Family: …" and joins only on Join (#246, #309) |
| 1 | Invite link | `GET /join` landing page (reads the code from the URL fragment, which never reaches the server, and offers "Mở trong ứng dụng") and `/.well-known/assetlinks.json` from the `APP_LINK_SHA256_FINGERPRINTS` env (#309, #329) | `https://<host>/join` App Link and `familyconnect://join#<code>` open Join a Family with the code previewed, never claimed (#309). The video keeps the in-app scanner <!-- PENDING: App Link verification with the release fingerprint on v1.0.0 (Ngọc Anh, #62) --> |
| 2 | Share location, see marker | Shares, upload, family locations (#86, #88), recipients (#244), expiry enforced on the server (#288) | Map reads `GET /v1/families/{id}/locations` every 15 s while visible, badge from the server's `freshness` (#103, #334). Share location: Everyone or picked members, 15 min, 30 min (default), 1 hour or Custom (#266, #269). The share screen asks for no location permission: grant it from the map's location button first |
| 3 | Context screen, adaptive interval | Not needed | Settings → Context shows connection, permissions, battery, last fix, freshness, latency, the applied interval ("Every N s") and its reason (`STATIONARY`, `MOVING`, `LOW_BATTERY`, …) (#299). `AdaptiveUpdatePolicy` picks 15 s moving, 30 s default, 90 s stationary or battery under 15% (#298, #347). Real-device measurement is still open <!-- PENDING: F29 measurement on real devices (Huy, Tuấn Anh, #102) and OS-limits evidence (Tuấn Anh, #63) --> |
| 4 | Stop sharing | `POST /v1/shares/{id}/stop`, idempotent (#86) | Share bar "Your family can see you · until HH:mm · Updates pause when the app is closed" and "Stop sharing" (#266, #270). B's map shows "Sharing off" with no marker within about 15 s |
| 5 | Check-in | Saved places, `POST /v1/families/{id}/checkins` and the timeline, source `MANUAL`, `VERIFIED` only when the fix is inside the place's radius with accuracy of 100 m or better (#294); a check-in at a `SHARED` place notifies the other members (#353) | Settings → Saved Places (Pick on map, arrival radius, Private or Shared) and Check-in & Timeline (#297) |
| 6 | Moments, reactions, comments | Private photo storage with EXIF and GPS stripped (#257, #277), moments and comments (#250, #264), reactions `PUT`/`DELETE /v1/moments/{id}/reaction`, five types, one per member (#339) | Feed, camera capture with Take photo (1–10 photos), optional Add location from the current fix with an editable place name, detail with comments (#263, #265, #324); reaction bar (#325) |
| 7 | Group chat, location snapshot | Chat, history, DMs, hints, inbox and location messages (#248, #274, #275, #316) | Messages, group and DM threads, realtime refresh (#271, #273, #291, #302, #314); map-pin button in the group composer takes one fix and sends it; tapping the card opens it on a map (#331) |
| 8 | Offline outbox, stale marker, no duplicates | Idempotency keys for shares, samples, families and messages (#238, #279); freshness `STALE` after 2 minutes | Room cache (#287), chat and moment outbox with WorkManager and the same `clientMessageId` (#293), offline banner and "Waiting to send" / "Not sent" chips (#334), drafts (#296) |
| 9 | GPS permission revoked | Not needed | The share stops with "Location access is off, so sharing stopped." (#348); the map shows "Location is off. Chat and Moments are still available." with Open Settings |
| 10 | Outsider gets 404 | On `main`, covered by e2e tests and the route security suite (#272) | Not needed |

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

- **Shot:** `A` creates the family "Gia đình Demo" (Families → Create Family) and lands on the
  members list as Owner. `A` opens Invite to Family (the QR and the code). Cut to `B`: Families →
  Join family → Scan QR code; "Family: Gia đình Demo" appears; B taps Join family. Cut to `A | B`: both see
  two members in the Family sheet.
- **EN:** "Alice creates a family and makes a one-time invite. The code expires in fifteen minutes,
  and the server stores only its hash. Bình scans it, checks the family name and joins."
- **VI:** "Alice tạo gia đình và tạo mã mời dùng một lần. Mã hết hạn sau mười lăm phút, máy chủ chỉ
  lưu bản băm. Bình quét mã, kiểm tra tên gia đình rồi tham gia."
- **Status:** on `main` (#241, #245, #246, #309). The code is single-use: a second Profile gets
  `409 INVITE_ALREADY_USED`, the original claimant's retry returns `200` without a second
  membership, and of two concurrent claims exactly one joins. The QR holds only the code; the scanner
  also accepts a `…/join#<code>` link, and any other QR shows "This isn't a Family invite QR code"
  with nothing sent. The scan only previews: nothing is claimed until B taps Join. The screen shows no
  countdown and does not renew the code; create the invite just before recording. Scanning the same
  QR after the join shows that it is already used. If the scanner is missing on `v1.0.0` (Play
  services module not downloaded), show B typing the code and change "scans it" to "types the code".
  Opening the link with the system camera goes to the `/join` page or, as a verified App Link, to
  Join a Family with the code previewed; keep the in-app scanner for the recording and do not mention
  links unless App Link verification was checked on `v1.0.0`.

### 2. Location (1:10–1:55, 45 s)

- **Shot:** `A` taps the location button on the map, the Android permission dialog appears, Alice
  picks "While using the app". `A` taps Share my location, keeps "Everyone" and 30 min (the default),
  taps Share with everyone; the bar "Your family can see you · until HH:mm" appears. `B` shows Alice's
  marker (at most 15 s later); zoom on the label with time and accuracy.
- **EN:** "Sharing is off by default. Android asks for location permission only when Alice uses
  location, and Alice turns sharing on herself, for thirty minutes. On Bình's phone, Alice's marker shows when it was captured and how
  accurate it is."
- **VI:** "Chia sẻ vị trí mặc định là tắt. Android chỉ hỏi quyền khi Alice dùng vị trí, và Alice tự
  bật chia sẻ trong ba mươi phút. Trên máy Bình, điểm của Alice hiển thị thời điểm ghi nhận và độ chính xác."
- **Status:** on `main` (#266, #269, #103). The share takes one fix (15 s timeout), then
  `POST /v1/shares` and `PUT /v1/shares/{id}/location`, and keeps sending while A's app is open.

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
- **Status:** on `main` (#298, #299, #347). Settings → Context shows the applied interval ("Every
  N s") and its reason: 15 s `MOVING` above 1.5 m/s with accuracy of 100 m or better, 30 s by default,
  90 s `STATIONARY` at 0.5 m/s or less, and 90 s `LOW_BATTERY` under 15%; it also shows connection,
  permissions, battery, last fix, freshness and latency, and "Copy log" with no coordinates. The
  policy reads the speed from the fix, so the mock location app must report a speed, or the interval
  stays at 30 s. Updates are sent only while A's app is on screen: never say "in the background".
  Fallback if the interval does not change on the device: keep the moving marker and replace the
  second and third sentences with "The Context screen shows what the app knows right now: the
  network, the permission, how accurate and how old the last fix is, and how often it sends." /
  "Màn hình Ngữ cảnh cho thấy những gì ứng dụng biết lúc này: mạng, quyền truy cập, độ chính xác và
  độ cũ của vị trí gần nhất, và tần suất gửi."
  <!-- PENDING: F29 measurement on real devices (Huy, Tuấn Anh, #102); device check of the interval change on v1.0.0 before recording (Huy W5-H2, Tuấn Anh W5-T5) -->

### 4. Control (2:45–3:15, 30 s)

- **Shot:** `A` taps Stop sharing (show that the share bar is always visible). `B` waits for the
  map's next refresh (every 15 s, jump cut); Alice has no marker and shows "Sharing off".
  There is no pull-to-refresh gesture on the map.
- **EN:** "Alice can stop at any time. The server revokes the share, so Bình can no longer read
  her location, not even the last one."
- **VI:** "Alice có thể dừng bất cứ lúc nào. Máy chủ thu hồi phiên chia sẻ, nên Bình không còn đọc
  được vị trí của cô ấy, kể cả vị trí cuối cùng."
- **Status:** on `main` (#86, #266). After a stop the server returns the share as `SHARING_OFF`
  with no sample fields, so the narration is what the API does.

### 5. Check-in (3:15–3:45, 30 s)

- **Shot:** `A` opens Settings → Check-in & Timeline, picks the shared place "Trường học" and taps
  Check in; the result shows "Manual" and "Verified" or "Not verified". `B` opens the timeline (or
  the inbox notification) and sees the new event.
- **EN:** "Without sharing a live location, Alice can still say where she is. She checks in at
  school, and Bình sees it in the timeline."
- **VI:** "Không cần chia sẻ vị trí liên tục, Alice vẫn có thể báo mình đang ở đâu. Cô ấy check-in
  ở trường, và Bình thấy sự kiện trên dòng thời gian."
- **Status:** on `main` (#294, #297, #353). The check-in is always `MANUAL`; it is `VERIFIED` only
  when the submitted fix is inside the place's arrival radius and accurate to 100 m or better,
  otherwise `UNVERIFIED`. The client cannot set either. A check-in at a `SHARED` place notifies the
  other members' inbox; a `PRIVATE` place notifies nobody, so use a `SHARED` "Trường học". Create the
  place before recording (Settings → Saved Places → Pick on map, with an arrival radius) and keep the
  mock location inside that radius.

### 6. Moments (3:45–4:30, 45 s)

- **Shot:** `A` opens the feed, taps the camera, takes a photo, turns on Add location (renames the
  place "Trường học"), writes a caption, posts. `B` opens the feed, taps a reaction, opens the moment
  and comments. `A` opens the moment and sees the comment.
- **EN:** "Alice posts a moment with a photo and a place. The place is optional and never added
  automatically. Bình reacts and comments. Photos are private to the family."
- **VI:** "Alice đăng một khoảnh khắc có ảnh và địa điểm. Địa điểm là tùy chọn và không bao giờ được
  tự động thêm vào. Bình thả cảm xúc và bình luận. Ảnh chỉ thành viên gia đình mới xem được."
- **Status:** on `main` (#250, #257, #263, #265, #325, #339). The post screen takes photos with the
  camera (Take photo, 1–10 photos), not from the gallery. Add location is off until Alice turns it on;
  it uses the current fix (synthetic here) and lets her rename the place. Each photo is re-encoded so
  EXIF and GPS are dropped, and one `requestId` per post means a double tap makes one moment.
  "Photos are private to the family" is what the code does: `GET /v1/media/{id}` streams a moment's
  photo only to an active member of its family, with no public URL. Reactions: five types, one per
  member, a second tap on my reaction removes it.

### 7. Chat (4:30–5:10, 40 s)

- **Shot:** `B` writes in the family chat. `A` replies, then taps the map-pin button in the
  composer. `B` sees the snapshot with its time and taps it to see it on a map.
- **EN:** "Bình writes in the family chat. Alice replies and sends her location as a snapshot: one
  point at one time, sent by a tap, never updated afterwards."
- **VI:** "Bình nhắn trong nhóm gia đình. Alice trả lời và gửi vị trí dạng ảnh chụp: một điểm tại một
  thời điểm, gửi bằng một lần chạm, không bao giờ tự cập nhật sau đó."
- **Status:** on `main` (#248, #275, #302, #331). The snapshot is shown with its capture time and
  accuracy, and the server never updates it (T09). The map-pin button is in the group chat only, takes
  one fix and sends it at once, with no preview. Photo in chat (#354, #355) uses the Photo Picker and
  only conversation members can download it; it is not part of the ten steps.

### 8. Failure (5:10–6:10, 60 s)

- **Shot:** `A` turns on airplane mode (show the system toggle). `A` Context screen shows Offline.
  `A` opens the chat: the banner "You're offline". `A` writes a message: it shows "Waiting to send". `B`
  shows Alice's marker as "Last seen" with its age instead of a live position (use a jump cut for the
  wait, with an `OVL` clock). `A` turns the network back on: the message is sent once; `B` sees
  exactly one copy.
- **EN:** "Now Alice loses the network. Her app keeps working: the message waits in an outbox. Bình
  does not see 'Alice is here now'. He sees how old the last location is. When the network returns,
  the message is sent once. The server uses a key per message, so a retry never creates a duplicate."
- **VI:** "Giờ Alice mất mạng. Ứng dụng vẫn hoạt động: tin nhắn chờ trong hàng đợi. Bình không thấy
  'Alice đang ở đây', mà thấy vị trí cuối cùng đã cũ bao lâu. Khi có mạng lại, tin nhắn được gửi một
  lần. Máy chủ dùng một khóa cho mỗi tin nhắn, nên gửi lại không bao giờ tạo bản trùng."
- **Status:** on `main`. A retried message is stored once (T13, #238), and the marker turns `STALE`
  two minutes after the last upload that arrived. The app keeps the message in the Room outbox and
  WorkManager sends it with the same `clientMessageId` once the network is back, also after the app is
  killed (#293); the offline banner and the delivery chips are #334. Keep A's app in the foreground
  and a share running: in airplane mode A's uploads fail, so airplane mode is what makes B's marker
  stale. Fallback if the outbox misbehaves on `v1.0.0`: show the failed message retried by hand (same
  key, one copy on B).

### 9. Permission (6:10–6:45, 35 s)

- **Shot:** `SC` or `A`: Android Settings, revoke Location for FamilyConnect while a share is
  running. Back in the app: no crash, the toast "Location access is off, so sharing stopped.", the
  map explains how to grant it again, chat and feed still open. `B` sees "Sharing off".
- **EN:** "If Alice removes the location permission, the app does not crash. It stops collecting,
  explains how to turn it back on, and chat and moments keep working."
- **VI:** "Nếu Alice gỡ quyền vị trí, ứng dụng không bị lỗi. Nó ngừng thu thập, hướng dẫn cách bật
  lại, còn trò chuyện và khoảnh khắc vẫn hoạt động."
- **Status:** on `main` (#348). The next update finds the permission gone, stops the share and never
  resumes it by itself; the map shows "Location is off. Chat and Moments are still available." with
  Open Settings.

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
  security suite (#272), which fails CI when a mounted route has no outsider entry.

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

- [ ] Both phones run the same release APK (`v1.0.0-rc9` or later; the code of the submission), not a debug build.
- [ ] The app points at the production server over HTTPS. `/health` answers before you start.
- [ ] `MIN_SUPPORTED_APP_VERSION` does not block `v1.0.0` (no "Update Family Connect" screen, #319).
- [ ] Each step above has been checked on the `v1.0.0` release APK, and each `PENDING` marker
      resolved. Strike or rewrite its step and narration if it is not there.
      <!-- PENDING: release-day check on v1.0.0 before recording (Huy W5-H2, Tuấn Anh W5-T5, #62) -->

**Accounts and data**

- [ ] Use only test accounts made for the demo: Alice (`A`), Bình (`B`) and Chi (outsider), with
      `@example.test`-style emails. No real names, phone numbers or personal emails on screen.
- [ ] Chi already belongs to a separate family, so step 10 shows a real cross-family request.
- [ ] Start from a clean state: Alice and Bình are not yet in a family together before step 1.
- [ ] Photos for step 6 are taken with the camera of a team-made scene, without faces of people who
      did not consent.
- [ ] Never show a JWT, refresh token, invite code you keep using, server password, Maps key or
      `.env` file. Blur tokens in step 10. Regenerate any invite shown on screen after recording.

**Location**

- [ ] Use synthetic coordinates only: a mock location app set in Developer options ("Select mock
      location app") or the emulator's extended controls, on a route in a public place (for example
      the university campus). Never record a home address. Label simulated GPS on screen.
- [ ] Prepare the shared place "Trường học" at public coordinates, with an arrival radius that
      contains the mock route, before recording step 5.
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
