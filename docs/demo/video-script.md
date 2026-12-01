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
- **Status** says whether the feature was on `main` on 1 Dec 2026, in an open pull request
  (*in review: #N*, a status note: the code exists and CI is green), in a draft pull request
  (*(draft: #N, owner X)*: the code exists, but the owner may still change or close it, and it
  must be merged and deployed before the recording), or not built. Every
  `<!-- PENDING: … -->` marker names the screen or run it still waits for and who owns it, and
  must be checked on `v1.0.0`. If a feature is cut (work plan Section 8), use the fallback given and remove the claim
  from the narration. Never narrate a feature that is not in the build.

## Status of the features the video needs (1 Dec 2026)

| Step | Feature | Backend | Android |
|---|---|---|---|
| 1 | Create family, QR invite | Create family, create invite: on `main`. Claim `POST /v1/invites/claim` (one locked transaction, `410 INVITE_UNAVAILABLE` for an unknown, expired, used or revoked code, replay by a member returns `200`) and Owner revoke *(draft: #168, #169, #170, owner Ngọc Anh)* | Create-group screen on `main`; the QR screen on `main` is a static placeholder ("No connection code is available to scan yet"), with no invite shown or scanned. Join by typing the code *(draft: #172, owner Ngọc Anh)*. QR scan is not drafted <!-- PENDING: QR scan with play-services-code-scanner (W2-N3, Ngọc Anh), not drafted --> |
| 1 | Invite link | Not built (`W3-N5`, `W3-N6`); cut step 3 | Not built (`W3-N7`) |
| 2 | Share location, see marker | Shares, upload, family locations: on `main` | Map reads `GET /v1/families/{id}/locations` every 30 s while visible, badge from the server's `freshness` *(draft: #164, owner Huy)*. The share screen still uses local data <!-- PENDING: share screen wired to POST /v1/shares (#21, W2-H2, Huy), not drafted --> |
| 3 | Context screen, adaptive interval | Not needed | Not built (`W3-T7`, `W3-H7`); cut step 4 <!-- PENDING: Context screen W3-T9 and UpdatePolicy W3-T7 (Tuấn Anh), W3-H7 (Huy), not drafted --> |
| 4 | Stop sharing | On `main` (`POST /shares/:id/stop`); replay and id validation fixed *(in review: #156)* | Button on `main`, not wired to the API. Once it is, B's map (#164) shows "Sharing off" with no marker within about 30 s <!-- PENDING: stop button wired to the API (#21, W2-H2, Huy), not drafted --> |
| 5 | Check-in | Saved places, `POST /v1/families/{id}/checkins` and the timeline, source `MANUAL`, `VERIFIED` only when the server's check of the fix passes *(draft: #173, #174, #175, owner Tuấn Anh)* | Not built <!-- PENDING: Saved places screen W3-T3 and Check-in screen W3-T4 (Tuấn Anh), not drafted --> |
| 6 | Moments, reactions, comments | Private photo storage *(draft: #165, owner Tuấn Anh)*; post, feed, edit, delete and comments *(draft: #176, #177, #178, owner Tuấn Anh)*. Reactions not drafted <!-- PENDING: reactions API #36 (W3-H6, Huy), not drafted --> | Capture and feed screens on mock data only <!-- PENDING: Create Moment W2-H4 (Huy), Feed W2-T7 (Tuấn Anh), comments sheet and reaction bar W3-N8 (Ngọc Anh), not drafted --> |
| 7 | Group chat, location snapshot | Chat, history, DMs, hints, inbox and location messages *(in review: #122-#150)* | Messages tab, group and DM thread, realtime refresh, location bubble *(in review: #130-#162)*. The button that sends a snapshot is not built <!-- PENDING: snapshot send button W3-T5 (Tuấn Anh), not drafted --> |
| 8 | Offline outbox, stale marker, no duplicates | Idempotency keys for shares, samples, families and messages (*in review: #122* for chat); freshness `STALE` after 2 minutes on `main` | A failed message stays in the thread and is retried with the same `clientMessageId` *(in review: #131)*; the Room outbox and offline banner are not built <!-- PENDING: Room cache #38, outbox #39, offline UI #41 (Huy), not drafted --> |
| 9 | GPS permission revoked | Not needed | Permission button on `main`; revoke recovery not built <!-- PENDING: permission revoke recovery #50 (W3-H4, Huy), not drafted --> |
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

- **Shot:** `A` creates the family "Gia đình Demo" and opens the QR invite (show the expiry). Cut to
  `B` scanning the QR, seeing the family name, confirming. Cut to `A | B`: both see two members.
- **EN:** "Alice creates a family and makes a one-time invite. The code expires in fifteen minutes,
  and the server stores only its hash. Bình scans it, checks the family name, and joins."
- **VI:** "Alice tạo gia đình và tạo mã mời dùng một lần. Mã hết hạn sau mười lăm phút, máy chủ chỉ
  lưu bản băm. Bình quét mã, kiểm tra tên gia đình và tham gia."
- **Status:** the claim API is drafted *(draft: #168, #169, #170, owner Ngọc Anh)*: the code is
  single-use, a replay by the same member returns `200` without a second membership, and five
  concurrent claims give exactly one join. On Android, B can join by typing the code *(draft: #172,
  owner Ngọc Anh)*; QR scan is not drafted. If the scanner is missing on `v1.0.0`, show B typing the
  code and change "scans it" to "types the code" in the narration. If the invite link (`W3-N7`) is
  built, add a 5-second cut of B opening the link instead; otherwise do not mention links.
  <!-- PENDING: QR scan (W2-N3, Ngọc Anh), not drafted; the claim needs #168-#170 and #172 merged -->

### 2. Location (1:10–1:55, 45 s)

- **Shot:** `A` taps Share Location, picks 30 minutes, Android permission dialog appears, Alice picks
  "While using the app". `B` shows Alice's marker; zoom on the label with time and accuracy.
- **EN:** "Sharing is off by default. Alice turns it on herself, for thirty minutes, and Android asks
  for permission only now. On Bình's phone, Alice's marker shows when it was captured and how
  accurate it is."
- **VI:** "Chia sẻ vị trí mặc định là tắt. Alice tự bật trong ba mươi phút, và Android chỉ hỏi quyền
  vào lúc này. Trên máy Bình, điểm của Alice hiển thị thời điểm ghi nhận và độ chính xác."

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
- **Status:** Context screen and adaptive policy are not built and are on the cut list. If cut,
  show only the moving marker and replace the second and third sentences with "Updates are sent
  every thirty seconds while the app is open." <!-- PENDING: Context screen W3-T9 and UpdatePolicy W3-T7 (Tuấn Anh), W3-H7 (Huy), not drafted -->

### 4. Control (2:45–3:15, 30 s)

- **Shot:** `A` taps Stop Sharing (show that the button is always visible). `B` opens the Family
  sheet (that triggers a refresh; the map also refreshes every 30 s, *draft: #164*); Alice has no
  marker and shows "Sharing off". There is no pull-to-refresh gesture in #164.
- **EN:** "Alice can stop at any time. The server revokes the share, so Bình can no longer read
  her location, not even the last one."
- **VI:** "Alice có thể dừng bất cứ lúc nào. Máy chủ thu hồi phiên chia sẻ, nên Bình không còn đọc
  được vị trí của cô ấy, kể cả vị trí cuối cùng."

### 5. Check-in (3:15–3:45, 30 s)

- **Shot:** `A` picks the place "Trường học" and checks in manually. `B` sees the new event in the
  timeline.
- **EN:** "Without sharing a live location, Alice can still say where she is. She checks in at
  school, and Bình sees it in the timeline."
- **VI:** "Không cần chia sẻ vị trí liên tục, Alice vẫn có thể báo mình đang ở đâu. Cô ấy check-in
  ở trường, và Bình thấy sự kiện trên dòng thời gian."
- **Status:** the API is drafted *(draft: #173 places, #174 check-in, #175 timeline, owner Tuấn Anh)*.
  The check-in is always `MANUAL`; it is `VERIFIED` only when the submitted fix is within 150 m of
  the place, accurate to 50 m and at most 2 minutes old, otherwise `UNVERIFIED`. The client cannot
  set either. A check-in at a `SHARED` place notifies the other members' inbox; a `PRIVATE` place
  notifies nobody, so use a `SHARED` "Trường học". The narration stays true. The Android screens are
  not drafted: if they are missing on `v1.0.0`, drop the step and give its 30 s to step 8.
  <!-- PENDING: Saved places screen W3-T3 and Check-in screen W3-T4 (Tuấn Anh), not drafted -->

### 6. Moments (3:45–4:30, 45 s)

- **Shot:** `A` picks a photo, attaches the place, writes a caption, posts. `B` opens the feed,
  reacts, comments. `A` sees the comment.
- **EN:** "Alice posts a moment with a photo and a place. The place is optional and never added
  automatically. Bình reacts and comments. Photos are private to the family."
- **VI:** "Alice đăng một khoảnh khắc có ảnh và địa điểm. Địa điểm là tùy chọn và không bao giờ được
  tự động thêm vào. Bình thả cảm xúc và bình luận. Ảnh chỉ thành viên gia đình mới xem được."
- **Status:** the API is drafted: private photo storage with EXIF and GPS stripped *(draft: #165,
  owner Tuấn Anh)*, post with photos and an optional place, feed, edit, soft delete and comments
  *(draft: #176, #177, #178, owner Tuấn Anh)*. "Photos are private to the family" is what the code
  does: `GET /v1/media/{id}` streams a moment's photo only to an active member of its family, with
  no public URL, and to nobody once the moment is deleted. Reactions are not drafted: if they are
  missing, drop "reacts and" from the narration. The Android screens are not drafted and the
  capture and feed screens use mock data: if they are not wired on `v1.0.0`, drop the step and say
  it is future work. <!-- PENDING: Create Moment W2-H4 (Huy), Feed W2-T7 (Tuấn Anh), comments sheet W3-N8 (Ngọc Anh), reactions #36 (W3-H6, Huy), not drafted -->

### 7. Chat (4:30–5:10, 40 s)

- **Shot:** `B` writes in the family chat. `A` replies, then sends a location snapshot. `B` sees the
  snapshot with its time.
- **EN:** "Bình writes in the family chat. Alice replies and sends her location as a snapshot: one
  point at one time, sent by a tap, never updated afterwards."
- **VI:** "Bình nhắn trong nhóm gia đình. Alice trả lời và gửi vị trí dạng ảnh chụp: một điểm tại một
  thời điểm, gửi bằng một lần chạm, không bao giờ tự cập nhật sau đó."
- **Status:** chat, realtime refresh and the location bubble exist *(in review: API #122-#150, Android
  #130-#162)*. The snapshot is shown with its capture time and accuracy, and the server never updates
  it (T09). The button that sends a snapshot from the thread is not built; if it is still missing on
  `v1.0.0`, show only the text exchange and drop the second sentence of the narration. Photo in chat
  is drafted *(draft: #166 API, #167 Android, owner Văn Bảo; needs media #165, owner Tuấn Anh)*: a
  `PHOTO` message may reference only a photo the sender uploaded to that family, and only members of
  that conversation can download it. It is not part of the ten steps; show it only if all three are
  merged. <!-- PENDING: snapshot send button W3-T5 (Tuấn Anh), not drafted -->

### 8. Failure (5:10–6:10, 60 s)

- **Shot:** `A` turns on airplane mode (show the system toggle). `A` Context screen shows "offline".
  `A` writes a message: it appears as "queued". `B` shows Alice's marker with "Updated 3 minutes ago"
  instead of a live position (use a jump cut for the wait, with an `OVL` clock). `A` turns the
  network back on: the message is sent once; `B` sees exactly one copy.
- **EN:** "Now Alice loses the network. Her app keeps working: the message waits in an outbox. Bình
  does not see 'Alice is here now'. He sees how old the last location is. When the network returns,
  the message is sent once. The server uses a key per message, so a retry never creates a duplicate."
- **VI:** "Giờ Alice mất mạng. Ứng dụng vẫn hoạt động: tin nhắn chờ trong hàng đợi. Bình không thấy
  'Alice đang ở đây', mà thấy vị trí cuối cùng đã cũ bao lâu. Khi có mạng lại, tin nhắn được gửi một
  lần. Máy chủ dùng một khóa cho mỗi tin nhắn, nên gửi lại không bao giờ tạo bản trùng."
- **Status:** the server side is built: a retried message is stored once (T13, *in review: #122*) and
  the marker turns `STALE` two minutes after the last upload (on `main`). The Room outbox, the
  "queued" state across app restarts and the Context screen are not built. Without them, show the
  failed message being retried after the network returns (same key, one copy on B). The stale label
  needs the share to stay active for more than two minutes after the last upload; plan the jump cut.
  <!-- PENDING: outbox #39 and offline UI #41 (Huy), Context screen W3-T9 (Tuấn Anh), not drafted -->

### 9. Permission (6:10–6:45, 35 s)

- **Shot:** `SC` or `A`: Android Settings, revoke Location for FamilyConnect. Back in the app: no
  crash, a message explains how to grant it again, chat and feed still open.
- **EN:** "If Alice removes the location permission, the app does not crash. It stops collecting,
  explains how to turn it back on, and chat and moments keep working."
- **VI:** "Nếu Alice gỡ quyền vị trí, ứng dụng không bị lỗi. Nó ngừng thu thập, hướng dẫn cách bật
  lại, còn trò chuyện và khoảnh khắc vẫn hoạt động."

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
- [ ] `MIN_SUPPORTED_APP_VERSION` does not block `v1.0.0` (no "update required" screen).
- [ ] Each feature with a `PENDING` marker above has been checked on `v1.0.0`. Strike or rewrite its step
      and narration if it is not there.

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
