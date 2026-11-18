# 10.2. Six-Week Work Plan by Person (Draft v2)

Detailed breakdown of the team split in [10-team-and-roadmap.md](10-team-and-roadmap.md). It builds on the feature list in [02-feature-catalog.md](02-feature-catalog.md), the API contracts in [07-database-design.md](07-database-design.md) (Section 7.4) and the test plan in [12-test-plan.md](12-test-plan.md).

Every task has an ID, a priority, an estimate in days and its dependencies, so each row can become one GitHub issue.

## 1. Roles

| Member | Strength | Backend | Android | Also owns |
|---|---|---|---|---|
| **Huy** | Mobile | Reactions (F14), 1 day only | App core (build, DI, network, token store), permissions (F04), map and sharing (F05–F07), Moments create + feed (F11–F13), offline: Room, drafts, outbox, WorkManager (F21), "update required" screen, plug-in of the adaptive update policy (F29). About 59% of all Android work. | Reviews every Android PR |
| **Ngọc Anh** | Backend | Owner of `schema.prisma`, `shared/`, Auth (F01), Family + Invite (F02–F03), privacy and revocation (F22), rate limit, retention, invite preview and landing page | Family + QR screen, invite link handling, Settings/Privacy screen, comments + reactions UI, edit/delete post | Staging and final deploy, authorization review, SRS/ERD sync |
| **Tuấn Anh** | Backend | Location (F06–F10) including saved places and check-in, Moments (F11–F14) including photo storage, EXIF stripping, comments | Saved places and Check-in screens, location snapshot in chat, Context screen (F28), adaptive update policy (F29) | Android CI, release APK, OS-limits report, demo seed data |
| **Văn Bảo** | Backend | Chat, DM, attachments (F16–F18), WebSocket gateway, notifications (F19), cursor sync, idempotency audit, minimum app version (`426`) | Login/Register, chat + DM screens, WebSocket client, Inbox screen | e2e and security test suite, backend CI, QA in week 6 |

To swap people between the three backend roles, change the names in the table and in the task IDs. Section 7 shows the resulting workload.

## 2. Working rules

**Flow**
- **Backend goes first.** Endpoints needed in week N must be on Swagger (`/docs`) by **Wednesday of week N** (Section 4). Until then, the Android author builds against a fake repository (a Retrofit interface plus an in-memory fake) so nobody waits.
- **Contract before code.** When a DTO changes, update Swagger first, then tell the consumer. Kotlin DTOs must match OpenAPI (Section 6.2).
- **Done means:** merged, tests green in CI, Swagger updated, issue closed. For an endpoint, "tests" includes the outsider test below.
- **Security is mandatory.** Every sensitive endpoint has an e2e test "an outsider from another family gets 404" (Section 12.2). Văn Bảo builds the helpers (`W1-B1`) and the route-coverage check (`W2-B4`). Whoever writes the endpoint writes the test.
- **Feature freeze: Sunday 27/12.** Week 6 is bug fixing, QA, documentation and stretch items only.

**Code ownership**
- **`api/prisma/schema.prisma` has one gatekeeper: Ngọc Anh.** Each module owner adds their own models in their own PR, with one migration per PR named `YYYYMMDD_<module>_<change>`. Never edit a migration that is already merged. Rebase on `main` before merging a schema PR.
- **Cross-module calls go through application ports** (Section 6.6), never by importing another module's infrastructure. There is no event bus in the MVP. Example: removing a member (`W3-N3`) calls a port that the location and chat modules implement.
- **Android screens written by backend members** copy the template from `W1-H4` (ViewModel + StateFlow + sealed UI state). Huy reviews every Android PR within 1 working day.
- **Every Android ViewModel with logic has a unit test** (fake repository + Turbine). Android CI (`W1-T7`) runs lint and unit tests on every PR.
- **New dependencies** start on the current stable major (Section 6.5) and the PR states why the dependency is needed.

**Process**
- **One GitHub issue per task row**, titled `[ID] title`, labelled `ready-for-agent` or `ready-for-human`. One parent issue per week. Each PR links to its issue.
- **Meetings:** Monday fixes the week's tasks. Wednesday is the contract check (chat message, no meeting). Friday demos the week's "Done when". Week 6 demo meeting moves to Thursday 31/12.
- **Start date: Monday 23/11/2026.** Each week runs Monday to Sunday. Friday 01/01/2027 is a public holiday, so week 6 has 4 working days.

## 3. Priorities, estimates and capacity

| Term | Meaning |
|---|---|
| **P0** | Needed for the demo and the Definition of Done. Never cut. |
| **P1** | Planned and valuable. Cut in the order of Section 8 if the team is behind. |
| **P2** | Stretch. Starts only when every P0/P1 task is done and no P0/P1 bug is open. |
| **Days** | Focused working days of one person, in steps of 0.5. Includes the unit and e2e tests of that task and rework after review. Expect an error of about 30%. |
| **Needs** | Task IDs or contracts that must exist before the task can finish. `–` means none. |

**Capacity.** One person has 5 working days per week. Meetings and PR review take 0.5, so **4.5 days are plannable** per week (3.5 in week 6, which has 4 working days). Huy's Android review is a visible row in his table. Saturday and Sunday are not planned and act as slack.

**The plan is filled to capacity for everyone.** The only buffers are the "reserve" rows and the weekend. This is why Section 8 (cut order) exists.

## 4. Contracts between people

| Contract | Backend owner | Consumers | Deadline |
|---|---|---|---|
| Auth (register, login, refresh, logout, error JSON shape) | Ngọc Anh | Huy, Văn Bảo (Login screen) | Wed 25/11 (week 1) |
| Family / Invite / Membership | Ngọc Anh | Huy (map, recipients), Ngọc Anh (Family screen) | Wed 02/12 (week 2) |
| ShareSession / LocationSample / freshness | Tuấn Anh | Huy | Wed 02/12 (week 2) |
| Conversation / Message / attachments | Văn Bảo | Văn Bảo (chat screens), Tuấn Anh (snapshot) | Wed 09/12 (week 3) |
| WebSocket hints | Văn Bảo | Văn Bảo (client) | Wed 09/12 (week 3) |
| Moment / Media | Tuấn Anh | Huy (create, feed) | Wed 09/12 (week 3) |
| Comment / Reaction | Tuấn Anh (comments), Huy (reactions) | Ngọc Anh (UI) | Wed 16/12 (week 4) |
| Saved place / Check-in | Tuấn Anh | Tuấn Anh (screens), Văn Bảo (notifications) | Wed 16/12 (week 4) |
| Notification, `NotificationPort` | Văn Bảo | Văn Bảo (Inbox), Tuấn Anh, Ngọc Anh (emit events) | Port on Mon 14/12, API on Wed 16/12 |
| Cursor sync, Idempotency-Key, `426` | Văn Bảo | Huy | Wed 23/12 (week 5) |

---

## 5. Plan by week

### Week 1 – Feasibility (Mon 23/11 – Sun 29/11/2026)

**Goal:** the app builds and runs on a real device, a GPS fix works, two accounts can register and log in, the backend skeleton and test harness exist.

**Huy** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-H1 | P0 | 1.0 | – | Build `app/` for the first time (JDK 17, Gradle sync). Verify and fix every version in `app/gradle/libs.versions.toml`. Run on an emulator and one real device. |
| W1-H2 | P0 | 1.0 | H1 | App skeleton: Hilt, Navigation Compose with an auth gate (logged out goes to Login), Material 3 theme, packages `auth/ family/ map/ moments/ chat/ core/`. |
| W1-H3 | P0 | 0.5 | H2, N3a | `core/network`: Retrofit + OkHttp + kotlinx.serialization, `Authorization` interceptor, API error model for the server's error JSON, `BuildConfig.API_BASE_URL`, `TokenStore` interface (implemented in `W2-H1`). |
| W1-H4 | P0 | 0.5 | H2, T6 | Template screen for the other three to copy: ViewModel + StateFlow + sealed UI state (Loading, Content, Empty, Error), repository interface with a fake, one ViewModel unit test. Add a short "how to add a screen" note to `app/README.md`. |
| W1-H5 | P0 | 1.5 | H1 | **Real-device PoC (GO/NO-GO).** Create a Google Maps API key restricted to the package name and SHA-1, keep it in `local.properties` (never in git). Show a map with `maps-compose`. Get a fix with `FusedLocationProviderClient` and a timeout (Precise and Approximate). Pick a photo with the Photo Picker. Run on at least 2 team devices. Write PoC notes: device, Android version, time to fix, accuracy, problems. The notes feed the OS-limits report (`W6-T2`). |

**Ngọc Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-N1 | P0 | 1.0 | – | Prisma: install, schema v0 (`profiles`, `refresh_tokens`, `families`, `family_members`, `family_invites` using the names in Section 7.2), first migration, `DATABASE_URL`, Postgres service in `docker-compose.yml` (check what exists first), a `db:migrate` script. |
| W1-N2 | P0 | 1.0 | – | `shared/`: `Clock`, `IdGenerator`, `TransactionRunner` (Prisma `$transaction`), `DomainError` base and the first errors, exception filter mapping to 403/404/409/410 with one JSON shape `{ code, message }`. In `main.ts`: global prefix `/v1` (`/health` stays unversioned) and a whitelisting `ValidationPipe`. Boundary lint passes. |
| W1-N3a | P0 | 0.5 | – | **Auth contract by Wed 25/11:** Swagger DTOs for register, login, refresh, logout, and the error JSON shape. |
| W1-N3b | P0 | 1.5 | N1, N2, N3a | Auth implementation: register, login, refresh (rotate on use, store only the hash), logout (revoke), argon2, `JwtAuthGuard`. Use-case unit tests with in-memory fakes. |
| W1-N4 | P0 | 0.5 | N1, N2 | `FamilyAccessPolicy` spike (membership check) and a sample `GET /families/:id` that returns 404 to outsiders. |

**Tuấn Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-T1 | P0 | 1.0 | – | Location domain in `modules/location/domain`: `ShareSession.isActive(now)` and `LocationFreshness` (FRESH, STALE, UNKNOWN, SHARING_OFF, plus the ACCURACY_LOW flag) per Section 6.4. Pure TypeScript. |
| W1-T2 | P0 | 0.5 | T1 | Unit tests with a fake `Clock`: the 2-minute boundary, expired and revoked shares, accuracy 100 m, implausible client timestamp. |
| W1-T3 | P0 | 0.5 | N1 | Prisma PR for `location_shares`, `location_share_recipients`, `location_samples` (Section 7.2 names). Ngọc Anh reviews as schema gatekeeper. |
| W1-T4 | P0 | 0.5 | – | Draft Swagger DTOs for `POST /shares`, `PATCH /shares/:id`, `PUT /shares/:id/location`, `POST /shares/:id/stop`, `GET /families/:id/locations`. Final contract is due Wed 02/12. |
| W1-T5 | P1 | 0.5 | – | Low-fidelity wireframes: Permission, Map + member card, Share sheet, Feed, Create Moment, Saved places, Check-in, Context. Huy approves. |
| W1-T6 | P0 | 0.5 | H1 | Add test dependencies to the version catalog: JUnit, MockK, Turbine, coroutines-test. Needed by `W1-H4`, so do it first. |
| W1-T7 | P1 | 1.0 | H1, T6 | **Android CI:** `.github/workflows/android.yml` running `assembleDebug`, `lint` and `testDebugUnitTest` with a Gradle cache. Add `assembleRelease` once the release build type exists (from week 4) so release-only problems such as shrinking and cleartext rules show up early. |

**Văn Bảo** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-B1 | P0 | 1.5 | N1 | e2e skeleton on a real Postgres: reset the DB between tests, helpers `createUser()`, `createFamily()` (inserts through Prisma), `loginAs()` (needs `N3b`), `expectOutsider404()`. |
| W1-B2 | P0 | 0.5 | B1, N4 | First cross-family test: a user from family B calls `GET /families/:id` of family A and gets 404. |
| W1-B3 | P1 | 1.0 | – | WebSocket spike: `@nestjs/websockets` with `ws` on Fastify in ESM, JWT in the handshake, one echo hint. Write a short finding: works or not. If not, the fallback in Section 8 applies. |
| W1-B4 | P0 | 0.5 | N1 | Prisma PR and draft DTOs for `conversations`, `conversation_members`, `messages` with `UNIQUE(sender_id, client_message_id)`. |
| W1-B5 | P0 | 0.5 | B1 | **Backend CI:** `.github/workflows/api.yml` with bun install, lint (including boundary rules), unit tests, e2e tests against a Postgres service, build. |
| W1-B6 | P1 | 0.5 | – | Low-fidelity wireframes: Login/Register, Family + QR, Settings/Privacy, Chat, DM, Inbox. |

**Done when:** GPS works on at least 2 team devices. Two accounts register and log in through the API. CI is green for the API and the Android app.
**GO/NO-GO (Fri 27/11):** based on `W1-H5` and `W1-B3`. If Maps or GPS does not work on the team's devices, drop the advanced GPS features and keep manual check-in and place tags. If WebSocket does not work, use the polling fallback in Section 8.

---

### Week 2 – Foundation (Mon 30/11 – Sun 06/12/2026)

**Goal:** two devices are in one family through a QR code. Device A shares a location and device B sees it.

**Huy** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-H1 | P0 | 1.0 | W1-H3, W1-N3b | `TokenStore` on DataStore. Refresh on 401 with a single flight (concurrent 401s trigger one refresh). Log out when the refresh fails. Auto login on app start. |
| W2-H2 | P0 | 0.5 | W1-H2 | F04 permission onboarding: explain before asking, handle Precise and Approximate, on permanent denial open Settings once (no loop), chat and feed stay usable. |
| W2-H3 | P0 | 1.5 | Family and location contracts (Wed 02/12) | Map screen (F05): member markers, accuracy circle, freshness badge taken from the server's `freshness` field (never the phone clock), member card (name, last update, accuracy), fallback status list when Maps fails. Build against a fake until Wednesday. |
| W2-H4 | P0 | 1.0 | Location contract (Wed 02/12) | Share on/off (F06): share sheet (whole family, duration), one fix with a timeout, `POST /shares` with `commandId`, `PUT /shares/:id/location` with `sampleId` and `seq`, Stop button always visible, handle denied, timeout, duplicate. The recipient picker comes in `W3-H3`. |
| W2-H5 | P0 | 0.5 | – | Review Android PRs (Login, Family, CI). |

**Ngọc Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-N1 | P0 | 1.0 | W1-N3b | F02: `POST /families` (idempotent by `requestId`, creates the OWNER in one transaction), `GET /families` (mine), `GET /families/:id/members`. |
| W2-N2 | P0 | 0.5 | N1 | F03: `POST /families/:id/invites`. OWNER only, random token, only the hash is stored, TTL with a server-side cap. |
| W2-N3 | P0 | 1.0 | N2 | `POST /invites/claim`: one transaction, safe against replay and two concurrent claims, idempotent for the same user, expired or used token returns 410 or 409, the raw token is never logged (T01). |
| W2-N4 | P0 | 0.5 | N3 | e2e: expired, used, replayed and racing tokens never create a second membership. Outsider gets 404 on the member list. |
| W2-N5 | P0 | 1.5 | N1–N3 (Wed 02/12), W1-H4 | Android: Family screen (members, roles), create family, QR generation with ZXing, QR scan with `play-services-code-scanner` and claim, manual code entry as a fallback. The link flow comes in `W5-N5`. |

**Tuấn Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-T1 | P0 | 0.5 | W1-T3 | `POST /shares`: shares only the caller's own location, recipients are the whole family or a list, `commandId` makes it idempotent, an expiry is required and capped. |
| W2-T2 | P1 | 0.5 | T1 | `PATCH /shares/:id`: change recipients. A removed recipient loses access immediately. |
| W2-T3 | P0 | 1.0 | T1 | `PUT /shares/:id/location`: reject revoked or expired shares, dedup by `client_sample_id`, an older `seq` never overwrites a newer sample, `received_at` from the server clock, validate coordinates and accuracy. |
| W2-T4 | P0 | 0.5 | T1 | `POST /shares/:id/stop`: idempotent. |
| W2-T5 | P0 | 1.0 | T3 | `GET /families/:id/locations`: recipient filter inside the use case, returns freshness, accuracy, `captured_at`, `received_at`. |
| W2-T6 | P0 | 1.0 | T1–T5 | e2e: T02, T03, T12, forged owner, a revoked member with the old `share_id`, duplicate sample, out-of-order `seq`. |

**Văn Bảo** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-B1 | P0 | 2.0 | W1-B4, W2-N1 | Chat backend (F16). The group conversation is created on first access (`get-or-create`, unique per family), so the chat module does not depend on the family use case. `POST /conversations/:id/messages` with `clientMessageId`, sender taken from the JWT. `GET /conversations/:id/messages` with cursor pagination. Membership checked in the use case. |
| W2-B2 | P0 | 0.5 | B1 | e2e: T13 (same `clientMessageId` twice gives one row), a forged `sender_id` is ignored. |
| W2-B3 | P0 | 1.0 | W1-H3, W1-N3b | Android: Login and Register screens on the template. Field validation, error mapping (duplicate email, wrong credentials). Uses the `TokenStore` interface. |
| W2-B4 | P0 | 1.0 | W1-B1 | Security regression suite v1: a parameterized outsider test over every registered route (guessed `family_id`, `share_id`, `conversation_id`). CI fails when a new route has no entry (T12). |

**Done when:** two devices are in one family through the QR. Device A shares a location and device B sees it with timestamp and accuracy. An outsider is blocked on every route so far.

---

### Week 3 – Social (Mon 07/12 – Sun 13/12/2026)

**Goal:** moments with photos and place tags work, a member can leave or be removed, WebSocket hints work.

**Huy** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-H1 | P1 | 2.0 | Moment contract (Wed 09/12) | Create Moment screen (F12, F13): Photo Picker, client-side downscale (longest side 1920 px, JPEG quality about 80), upload with progress and retry, caption, optional place (manual pick or current location, never on by default), time (defaults to now, editable), one `requestId` per submit so a double tap creates one post. Start with a fake API until Wednesday. |
| W3-H2 | P1 | 1.5 | Moment contract (Wed 09/12) | Feed screen (F11): cursor pagination, empty/loading/error states, Coil with the auth header, post detail, deleted post and broken image handled. |
| W3-H3 | P0 | 0.5 | W2-N1, W2-T1 | Recipient picker for sharing (F06): whole family or specific members, wired to `POST /shares` and `PATCH /shares/:id`. |
| W3-H4 | P0 | 0.5 | – | Review Android PRs (Settings, Login). |

**Ngọc Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-N1 | P0 | 0.5 | – | F01 profile: `GET /me`, `PATCH /me` (display name; email cannot be changed). Owner only. |
| W3-N2 | P0 | 1.0 | W2-N1 | F02 leave and ownership: `POST /families/:id/leave`. The OWNER must first `POST /families/:id/transfer-ownership` or dissolve the family. All transactional. |
| W3-N3 | P0 | 1.0 | W2-T4, W2-B1 | Remove member (OWNER) and revocation (T10): the membership becomes inactive, the user's active shares are stopped, the user is removed as a recipient and leaves the conversations (`left_at`). Agree the ports with Tuấn Anh and Văn Bảo on Monday. Applies to leave and remove. |
| W3-N4 | P0 | 1.0 | W3-N1 | F22 backend: `GET /me/privacy` (my active shares, who can see my location) and `POST /me/deletion-requests` (stores the request only; the UI says it is processed manually). |
| W3-N5 | P0 | 1.0 | N4, N1, W1-H4 | Android Settings/Privacy screen: edit name, who can see my location, stop all sharing, leave family (with the owner flow), request data deletion, log out. |

**Tuấn Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-T1 | P1 | 1.5 | – | Photo storage backend: `POST /families/:id/media` (multipart), hard size cap (10 MB), jpeg/png/webp checked by magic bytes, random file names on a local volume, `GET /media/:id` streams only after a membership check (404 for outsiders), no static or public path. |
| W3-T2 | P1 | 0.5 | T1 | Strip EXIF and GPS tags on upload by re-encoding (choose the image library under the dependency policy). A test proves the GPS tags are gone (Section 13). |
| W3-T3 | P1 | 1.5 | T1 | Moments backend: `POST /families/:id/moments` (`requestId` idempotent, media refs, optional place and `moment_at`), `PATCH`, `DELETE` (soft), `GET /families/:id/moments` with a cursor. Contract by Wed 09/12. |
| W3-T4 | P1 | 1.0 | T1–T3 | e2e: T08 post part, an outsider cannot list or read a post or photo, a photo without membership gets 404, duplicate `requestId`, oversize and wrong type rejected, EXIF test. |

**Văn Bảo** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-B1 | P1 | 1.5 | W1-B3 | WebSocket gateway: JWT on handshake, rooms per family and conversation joined only after a membership check, hints carry ids only (`message.created`, `location.updated`, `moment.created`, `notification.created`), nothing sensitive in the payload, the socket leaves a room when membership ends. |
| W3-B2 | P1 | 1.0 | W2-B1 | DM backend (F17): get-or-create with a unique `direct_pair_key` (sorted user ids), safe against both users creating at once, both must be active members. |
| W3-B3 | P1 | 1.0 | W3-T1 | Message types (F18 backend): photo (media id) and location snapshot (lat, lon, accuracy, `captured_at`, immutable, never updated afterwards). |
| W3-B4 | P0 | 1.0 | B1, W3-T3 | Cross-family tests for moments, media and messages. Forged `sender_id`. A removed member cannot read new messages. A WebSocket subscribe to a foreign conversation is rejected. |

**Done when:** A posts a photo with a place tag and B sees it in the feed. Another family cannot see the post or the photo. A member can leave, and a removed member loses access at once (T10). A WebSocket hint reaches the other device.

---

### Week 4 – Communication (Mon 14/12 – Sun 20/12/2026)

**Goal:** chat and DM work between two devices, comments and reactions work, saved places and check-in exist on the backend, staging is reachable from two networks.

**Huy** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-H1 | P0 | 1.5 | W2-N1, W2-B1, W3-T3 | Room foundation (F21): database, `cached_family_members`, `cached_messages`, `cached_moments`, `sync_metadata`. Repositories read the cache first and then refresh. TTL. Purge on logout and on removal. |
| W4-H2 | P1 | 1.5 | W2-H4 | F07 session: 15/30/60 minutes, periodic updates only while the app is in the foreground (interval plus significant change). The interval comes from an `UpdatePolicy` interface with a fixed 30-second default, replaced by `W5-T3` later. Stop at expiry (the server checks too), a banner when the app goes to the background saying updates may stop. |
| W4-H3 | P1 | 1.0 | W3-T3 | **Backend:** reactions (F14): `PUT /moments/:id/reaction` (add or change), `DELETE` (remove), one reaction per user per moment, counts in the feed DTO, cross-family e2e test. Lives in Tuấn Anh's `moments` module in separate files. Tuấn Anh reviews. |
| W4-H4 | P0 | 0.5 | – | Review Android PRs (chat screens, WebSocket client, comments UI). This is the heaviest review week. |

**Ngọc Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-N1 | P1 | 0.5 | – | Rate limit login and invite claim (per IP and per account) and tests. |
| W4-N2 | P1 | 0.5 | Decision of Section 11.1 | **VPS and domain** (Section 11): the VPS and the domain are bought (decided by Fri 11/12). Point the DNS record, create a non-root deploy user, SSH by key only, root and password login off, `ufw` allowing 22, 80 and 443, install Docker with the compose plugin. |
| W4-N3 | P1 | 1.5 | W4-N2, W1-B5 | **Deploy pipeline** (Section 11): production compose file (`api`, `postgres`, `caddy`), Caddy with automatic HTTPS and WebSocket upgrade, `/docs` behind basic auth, secrets only in a server-side env file (JWT secret, DB password), volumes for Postgres and media, images built in CI and pushed to GHCR, nightly `pg_dump` and media copy, `restart: unless-stopped`, an uptime check on `/health`, a smoke check of register and login. |
| W4-N4 | P1 | 1.0 | W4-T1 (Wed 16/12), W4-H3 | Android: comments sheet (add, edit, delete own) and reaction bar with counts. Optimistic update with rollback. |
| W4-N5 | P1 | 0.5 | W3-H1, W3-T3 | Android: edit and delete your own post (reuses the Create Moment screen, confirm before delete). |
| W4-N6 | P1 | 0.5 | W2-N2 | Invite preview backend: `POST /invites/preview` takes the token in the body and returns the family name, inviter name and expiry only when the invite is valid. Rate limited like claim. Never logs the token. Used by the join confirmation screen in `W5-N5`. |

**Tuấn Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-T1 | P1 | 1.0 | W3-T3 | Comments backend (F14): add, edit, delete own (soft), paginated list, outsider 404. Contract by Wed 16/12. Calls `NotificationPort` (`W4-B1`). |
| W4-T2 | P1 | 1.5 | W1-T3 | Saved places backend (F08): CRUD, visibility `PRIVATE` or `SHARED` (a private place is visible only to its creator), pick-on-map needs no GPS, duplicate and coordinate validation, cross-family tests. |
| W4-T3 | P1 | 1.0 | W4-T2 | Check-in backend (F09): `POST /families/:id/checkins` (`requestId`, IN or OUT, source `MANUAL`). `VERIFIED` only when the server's distance check on the submitted fix passes and accuracy is good enough, otherwise `UNVERIFIED`. The client cannot set it. Paginated timeline. Double check-in handled. |
| W4-T4 | P1 | 0.5 | W3-B3, W4-B2 | Android: send a location snapshot in chat (preview, send) and open it on the map (T09). Reuses Văn Bảo's chat screen and Huy's map. |
| W4-T5 | P1 | 0.5 | T2, T3 | e2e: T07 backend part, check-in idempotency, a private place is hidden from other members. |

**Văn Bảo** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-B1 | P1 | 2.0 | W2-B1, W3-B2 | Notifications backend (F19): `NotificationPort` published on Mon 14/12, dedup key (recipient, event type, entity), `GET /notifications` with a cursor, mark read, mark all read, unread count. Event types: `MEMBER_JOINED`, `COMMENT_ADDED`, `CHECKIN_CREATED`, `DM_RECEIVED`, `GROUP_MESSAGES`. **Group chat messages are collapsed:** one inbox row per recipient per conversation (for example "5 new messages in the family chat") that is updated in place with a count and the latest time. Opening the chat marks it read, and the next message starts a new row. A deleted target is skipped. Includes dedup and collapse tests. |
| W4-B2 | P0 | 1.5 | W2-B1, W3-B2 | Android chat: group chat (P0), DM list and thread (P1), send with `clientMessageId`, optimistic pending state, pagination, merge out-of-order messages by server id and time. |
| W4-B3 | P1 | 1.0 | W3-B1 | Android WebSocket client (OkHttp): connect after login, reconnect with backoff, refetch over REST on a hint, refetch on resume. |

**Done when:** chat and DM work between two devices, a location snapshot can be sent and opened (T09), there are no duplicate messages. B comments and reacts on A's post (T08 complete). Staging is reachable from two different networks.

---

### Week 5 – Reliability (Mon 21/12 – Sun 27/12/2026)

**Goal:** offline, revoke, permission-denied and restart cases work. **Feature freeze on Sunday 27/12.**

**Huy** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W5-H1 | P0 | 2.0 | W4-H1 | Outbox and WorkManager (F21): `sync_outbox` (idempotency key, `attempt_count`, backoff, error), states `QUEUED/SENDING/SENT/FAILED`, supports text messages, posts (check that the photo file still exists) and check-ins. Retries reuse the same `clientMessageId` or `requestId`. Cleared on logout and removal. Nothing is re-sent after a revoke (T05, T06). |
| W5-H2 | P0 | 0.5 | H1 | Drafts: `moment_drafts` and one message draft per conversation, restored after process death. |
| W5-H3 | P0 | 0.5 | W4-H1 | Stale and offline UI: offline banner, age of the last update on markers (never "live"), pending and failed chips, retry button. |
| W5-H4 | P0 | 0.5 | W5-B3 (Wed 23/12), W5-T5 | Revoked location permission recovery (T04), state restored after restart, logging in on a new device does not turn an old share back on (T11) by reconciling `local_share_state` with the server. |
| W5-H5 | P1 | 0.5 | W5-B4 | "Update required" screen on `426 APP_UPDATE_REQUIRED`. The app sends `X-App-Version`. Cached data stays readable. |
| W5-H6 | P0 | 0.5 | – | Review Android PRs (Saved places, Check-in, Context, Inbox). |

**Ngọc Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W5-N1 | P1 | 1.0 | W2-T3 | Retention job (Section 7.5): delete `location_samples` older than 24 hours, clean expired shares, tested with a fake `Clock`. |
| W5-N2 | P1 | 0.5 | W3-T1 | Orphan media cleanup (F12): media never attached to a moment after a set time is deleted. Job and test. |
| W5-N3 | P0 | 1.5 | all endpoints | **Authorization review:** a table of every route against unauthenticated, outsider, member and owner. Add every missing test. Check the `/v1` prefix. Check that no endpoint trusts a client-sent user id. |
| W5-N4 | P1 | 0.5 | W4-N3 | **Invite link landing page.** The link is `https://<staging-host>/join#<code>`. The code sits in the URL fragment, so the server, its access logs and chat link-preview bots never see it. The API serves a small static page at `/join` (unversioned, public). Its script reads the fragment, shows the code, and offers a button that opens `familyconnect://join?code=...`. The API also serves `/.well-known/assetlinks.json` with the debug SHA-256 fingerprint (the release fingerprint is added in `W6-N1`) so Android verifies the app link. These two routes are the only public routes besides `/health`, and they appear in the authorization review table (`W5-N3`). |
| W5-N5 | P1 | 1.0 | W5-N4, W4-N6, W2-N5 | **Android invite link handling.** Intent filters for the verified `https` link (`autoVerify`) and the `familyconnect://join` scheme. Read the code from the fragment or the query. Keep a pending code across login and register. Show a confirmation screen with the family name (from `W4-N6`) and never join without a tap. Clear the pending code on logout. A "Share invite" button on the QR screen sends the link and the code as text. ViewModel unit test for the pending-code flow. |

**Tuấn Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W5-T1 | P1 | 1.0 | W4-T2 | Android Saved places screen: list, add by picking on the map (no GPS needed), name, visibility, delete. |
| W5-T2 | P1 | 1.0 | W4-T3 | Android Check-in / Check-out screen and timeline. Shows the `MANUAL` and `UNVERIFIED` labels honestly (T07). |
| W5-T3 | P1 | 1.0 | W4-H2 | **Adaptive update policy (F29):** a pure Kotlin `UpdatePolicy(speed, batteryPct, accuracy)` that returns the interval between two sends. Proposed values for testing: moving 15 s, default 30 s, stationary or battery below 15% 90 s. The interval never exceeds 90 s, so the receiver still sees FRESH (limit 2 minutes, Section 6.4). Speed comes from the fused location fix and battery from `BatteryManager`, so no new permission. Unit tests: boundaries, GPS jitter while stationary, missing speed falls back to the default, poor accuracy never speeds it up. |
| W5-T4 | P1 | 1.0 | W4-H1, W2-H4 | **Context screen (F28)** under Settings: network state, location permission, last fix accuracy and age, own share state, server freshness, outbox counts by state, current interval and its reason, and capture-to-receive-to-render latency of the last samples (server `received_at`). Reads the real components, not fake data. A "copy log" action exports JSON without coordinates. Huy reviews. |
| W5-T5 | P0 | 0.5 | W2-T3 | Location edge cases: T14 (low accuracy never concludes "arrived"), T15 (the share expires on the server with no app signal), T11 backend (a new login does not reactivate a stopped share). |

**Văn Bảo** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W5-B1 | P1 | 1.0 | W4-B1 | Android Inbox screen: list, unread badge on the navigation bar, mark read, open the target, deleted target handled. |
| W5-B2 | P0 | 1.0 | – | Idempotency audit: a table of every create endpoint and its natural key (`requestId`, `clientMessageId`, `commandId`, `sampleId`). Add a generic `Idempotency-Key` only where no natural key exists. A test per endpoint: same key twice gives one record. |
| W5-B3 | P1 | 1.5 | W3-T3, W4-B1 | Cursor sync API: `?since=<cursor>` for members, messages, moments, notifications, returning changes and tombstones so the app reconciles after being offline. In Swagger by Wed 23/12. |
| W5-B4 | P1 | 0.5 | – | `MIN_SUPPORTED_APP_VERSION`: a guard reads `X-App-Version` and returns `426 APP_UPDATE_REQUIRED` on business routes. `/health` and token refresh are exempt. Value from an environment variable. Test. |
| W5-B5 | P0 | 0.5 | W2-B4 | Finish the Section 12.2 security suite: every checklist line maps to a test. Add `oasdiff breaking` to CI against the spec on `main`. |

**Done when:** the demo script steps 8 (network off, outbox, no duplicate on reconnect), 9 (revoked permission, app keeps running) and 10 (outsider rejected) work on two devices. The app restarts without losing state. The Context screen shows network, permission and freshness changes live. A shared invite link opens the app and joins the family after the user confirms. Feature freeze holds.

---

### Week 6 – Stabilize (Mon 28/12/2026 – Sun 03/01/2027)

**Goal:** the demo runs repeatedly with no P0/P1 bug. Only bug fixes, QA, documentation and stretch items. Friday 01/01 is a holiday, so the demo meeting is on Thursday 31/12.

**Huy** (3.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W6-H1 | P0 | 1.5 | freeze | Test on 2–4 real devices, at least one on a different Android version, on Wi-Fi and on mobile data. Fix UX bugs. |
| W6-H2 | P0 | 1.0 | H1 | Record the demo video following the 10 steps of [14-demo-and-defense.md](14-demo-and-defense.md). |
| W6-H3 | P0 | 0.5 | – | Reserve for bugs. Demo rehearsal (0.5 day per person) is taken from the reserve rows. |
| W6-H4 | P1 | 0.5 | W5-T3 | Plug `UpdatePolicy` into the F07 loop (allowed after the freeze: the policy is merged and tested in week 5). Count sends against a fixed 30-second baseline and save the log for the OS-limits report. |

**Ngọc Anh** (3.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W6-N1 | P0 | 1.0 | W6-T4 | Final deploy on the VPS from the release tag: add the release SHA-256 fingerprint to `assetlinks.json`, apply migrations on a clean database, back up the database and media and restore once to prove the backup works, check that `/docs` is behind basic auth and matches the release spec. |
| W6-N2 | P0 | 0.5 | – | Update the README and write the demo run instructions. |
| W6-N3 | P0 | 0.5 | – | Sync the SRS with what was built: ERD and data dictionary against the final Prisma schema, export the final OpenAPI, mark features that were not built as future work in the Definition of Done. |
| W6-N4 | P0 | 1.5 | – | Reserve for bugs. |

**Tuấn Anh** (3.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W6-T1 | P1 | 0.5 | – | Seed script for demo data (family, members, posts, photos, check-ins). |
| W6-T2 | P0 | 1.5 | W1-H5 notes | **OS-limits report** (required by the Definition of Done): background location limits, Doze, foreground service, what was observed on the team's devices (from the `W1-H5` notes), measured capture-to-receive-to-render timestamps (Section 12.3), the F29 result (number of sends against a fixed 30-second interval), what the app does not promise. |
| W6-T3 | P0 | 0.5 | – | Reserve for bugs (location and moments first). |
| W6-T4 | P0 | 1.0 | freeze | **Release APK** (Section 11): release keystore, `release` build type pointing to `https://<domain>/` with cleartext off, version code and name, the Maps key allows the release SHA-1, a `release.yml` workflow that builds and signs the APK on a `v*` tag and attaches it to a GitHub Release, install on at least 2 devices and run demo steps 1 to 10 on it. |

**Văn Bảo** (3.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W6-B1 | P0 | 2.0 | freeze | Run end-to-end flows A–E and tests T01–T15 on real devices and on staging. Record the results in a table appended to [12-test-plan.md](12-test-plan.md). |
| W6-B2 | P0 | 0.5 | – | Triage P0/P1 bugs every day and track them until closed. |
| W6-B3 | P0 | 0.5 | – | Final run of the security suite and `oasdiff breaking` against the release spec. |
| W6-B4 | P0 | 0.5 | – | Reserve for bugs. |

**Stretch (P2).** Start only when all tasks above are done, no P0/P1 bug is open, and the reserve rows are unused. Specs: F25–F27 in [04-specs-location.md](04-specs-location.md).

| ID | Pri | Days | Owner | Task |
|---|---|---|---|---|
| W6-S1 | P2 | 0.5 | Tuấn Anh | F25 backend: optional `batteryPct` (0–100, 400 if out of range) on `PUT /shares/:id/location`, returned by `GET /families/:id/locations`. Adding a field does not break `/v1`. |
| W6-S2 | P2 | 0.5 | Huy | F25 Android: read `BatteryManager` (no permission), send with each sample, show on the member card, soft hint below 15%. Needs `S1`. |
| W6-S3 | P2 | 0.5 | Tuấn Anh | F26 Android: "Arrived" button. One tap creates a manual check-in and posts "Arrived at [place]" to group chat through the outbox. A private place is not named in chat without confirmation. No new endpoint. Needs `W5-H1`. |
| W6-S4 | P2 | 1.0 | Ngọc Anh | F27 quick status: `PUT` and `DELETE /families/:id/members/me/status` (text up to 40 characters, emoji, 1 h / 4 h / end of day), expired status never returned, outsider 404. Android bottom sheet on the Family screen. |
| W6-S5 | P2 | 0.5 | Huy | F27: show the status on the member card. Needs `S4`. |
| W6-S6 | P2 | 1.0 | Ngọc Anh | Avatar upload and display (F01), reusing photo storage. Until then the UI shows initials. |
| W6-S7 | P2 | 1.0 | Văn Bảo | Three Compose smoke tests (login, share toggle, chat send), run locally on an emulator. |
| W6-S9 | P2 | 0.5 | Ngọc Anh | Refresh-token reuse detection: a reused rotated token revokes the whole token family. Logout everywhere. |
| W6-S8 | P2 | 1.0 | Ngọc Anh | `audit_events` table and `AuditLog` port. Record: member removed, ownership transferred, invite created and claimed, share stopped by revoke, family dissolved. The metadata never holds coordinates or raw tokens. Not exposed through the API. |

F15 (album), F20 (SOS), F23 (geofence) and F24 (foreground service) are **not scheduled**. They are recorded as future work in the Definition of Done unless the team is far ahead.

**Done when:** the demo runs many times in a row with no P0/P1 bug. Every Definition of Done item has evidence (Section 9).

---

## 6. Planned load per person per week (days)

| Week | Huy | Ngọc Anh | Tuấn Anh | Văn Bảo | Capacity |
|---|---|---|---|---|---|
| 1 | 4.5 | 4.5 | 4.5 | 4.5 | 4.5 |
| 2 | 4.5 | 4.5 | 4.5 | 4.5 | 4.5 |
| 3 | 4.5 | 4.5 | 4.5 | 4.5 | 4.5 |
| 4 | 4.5 | 4.5 | 4.5 | 4.5 | 4.5 |
| 5 | 4.5 | 4.5 | 4.5 | 4.5 | 4.5 |
| 6 | 3.5 | 3.5 | 3.5 | 3.5 | 3.5 |
| **Total** | **26.0** | **26.0** | **26.0** | **26.0** | 26.0 |

Stretch items are not counted. Reserve rows inside the totals: Huy 0.5 (week 6), Ngọc Anh 1.5 (week 6; none in weeks 4 and 5 after the invite link was added), Tuấn Anh 0.5 (week 6), Văn Bảo 0.5 (week 6).

**Where the plan is tight**
- **Week 4, Huy and Văn Bảo.** Huy builds Room, the F07 session and reactions while reviewing the most PRs. Văn Bảo builds notifications, chat screens and the WebSocket client. If either slips, apply Section 8 steps 4 to 7 first.
- **Week 5, everyone.** The feature freeze is a hard stop. Anything not merged by Sunday 27/12 is cut.
- **Wednesday contracts.** Huy's weeks 2 and 3 depend on Wednesday contracts. Fake repositories are mandatory until the contracts land.

## 7. Workload split (days of planned work)

| Member | Android | Backend | Other (tests, CI, deploy, docs, QA, review, reserve) | Total |
|---|---|---|---|---|
| Huy | 20.0 (59% of Android) | 1.0 (2% of backend) | 5.0 | 26.0 |
| Ngọc Anh | 5.0 (15%) | 14.0 (32%) | 7.0 | 26.0 |
| Tuấn Anh | 4.5 (13%) | 16.0 (37%) | 5.5 | 26.0 |
| Văn Bảo | 4.5 (13%) | 12.5 (29%) | 9.0 | 26.0 |
| **Team** | **34.0** | **43.5** | **26.5** | **104.0** |

Huy has no room for more backend work in weeks 2 to 5. If Huy finishes early, the first candidates to move to him are saved places (`W4-T2`, 1.5 days) and the minimum app version (`W5-B4`, 0.5 day).

## 8. Cut order if the team is behind

**Trigger.** At a Friday meeting, if a P0 task of the week is not done and the slip is 2 days or more, cut the next unchecked step from this list and move the freed people onto the P0 task. Checkpoints: Fri 27/11 (GO/NO-GO), Fri 11/12, Fri 18/12, Fri 25/12.

| Step | Cut | Saves | What still works | Notes |
|---|---|---|---|---|
| 1 | Stretch items `W6-S1` to `W6-S7` | 0 (not in plan) | Everything | Never start before all P0/P1 are done. |
| 2 | F20, F23, F24 | 0 (not scheduled) | Everything | Record as future work. |
| 3 | Invite link (`W4-N6`, `W5-N4`, `W5-N5`) | 2.0 | QR and typed code still join a family | Remove the link lines from the F03 spec. |
| 4 | F28 Context screen and F29 adaptive policy (`W5-T3`, `W5-T4`, `W6-H4`) | 2.5 | Fixed 30-second updates, no panel | Remove their lines from the Definition of Done. |
| 5 | F18 photo in chat (half of `W3-B3`, part of `W4-B2`) | about 1.0 | Location snapshot in chat (demo step 7) | Keep the location snapshot. |
| 6 | F07 session (`W4-H2`) | 1.5 | Manual share with a duration (F06) | Keep the "may stop in background" wording. |
| 7 | F17 DM (`W3-B2`, part of `W4-B2`, DM events) | about 1.5 | Group chat | Update the Definition of Done. |
| 8 | WebSocket gateway and client (`W3-B1`, `W4-B3`) | 2.5 | Chat and map | Replace with refetch on resume and a 15-second poll while chat or map is open. Decide at Fri 27/11 from `W1-B3`. |
| 9 | F19 Inbox (`W4-B1`, `W5-B1`) | 3.0 | Comments and check-ins still work | The Definition of Done lists notifications, so edit it explicitly. |
| 10 | Hardening: rate limit, orphan cleanup (`W4-N1`, `W5-N2`) | 1.0 | Core security (membership checks, hashing, rotation) | Last, because the defense questions focus on security. |

**Never cut (P0):** Auth, Family and Invite, permissions onboarding, map, share and Stop, freshness, group chat, offline cache and outbox, privacy controls and revocation, the cross-family security tests, the OS-limits report.

## 9. Traceability

**Tests T01–T15** ([12-test-plan.md](12-test-plan.md))

| Test | Covered by |
|---|---|
| T01 | `W2-N3`, `W2-N4` |
| T02, T03, T12 | `W2-T6`, `W2-B4` |
| T04 | `W5-H4` |
| T05, T06 | `W5-H1`, `W5-H3` |
| T07 | `W4-T3`, `W4-T5`, `W5-T2` |
| T08 | `W3-T4`, `W4-T1`, `W4-N4` |
| T09 | `W4-T4` |
| T10 | `W3-N3` |
| T11 | `W5-H4`, `W5-T5` |
| T13 | `W2-B2`, `W5-B2` |
| T14, T15 | `W5-T5` |
| All, on real devices | `W6-B1` |

**Definition of Done** ([16-definition-of-done-and-references.md](16-definition-of-done-and-references.md))

| Item | Covered by |
|---|---|
| APK runs on at least 2 real devices | `W1-H5`, `W6-H1`, `W6-T4` |
| API runs on a rented VPS over HTTPS, signed release APK available | `W4-N2`, `W4-N3`, `W6-N1`, `W6-T4` |
| Auth, Family, Invite, server-side authorization | `W1-N3b`, `W1-N4`, `W2-N1` to `W2-N3`, `W5-N3` |
| Map, manual and session sharing, Stop, freshness | `W2-T1` to `W2-T5`, `W2-H3`, `W2-H4`, `W3-H3`, `W4-H2` |
| Saved places and check-in | `W4-T2`, `W4-T3`, `W5-T1`, `W5-T2` |
| Moments, photos, place, comments, reactions | `W3-T1` to `W3-T3`, `W3-H1`, `W3-H2`, `W4-T1`, `W4-H3`, `W4-N4` |
| Context screen and adaptive update policy, with a measured comparison | `W5-T3`, `W5-T4`, `W6-H4`, `W6-T2` |
| Group chat, DM, photo and location | `W2-B1`, `W3-B2`, `W3-B3`, `W4-B2`, `W4-T4` |
| Notifications and privacy controls | `W4-B1`, `W5-B1`, `W3-N1` to `W3-N5` |
| Room cache, drafts, outbox, offline demo | `W4-H1`, `W5-H1` to `W5-H4` |
| 8+ edge cases tested | `W6-B1` |
| Cross-family security tests | `W2-B4`, `W3-B4`, `W5-B5`, `W5-N3` |
| `/v1` and versioning policy, `oasdiff` check | `W1-N2`, `W5-B4`, `W5-B5` |
| SRS, ERD, API contracts, assignment table, demo video, OS-limits report | `W6-N3`, this file, `W6-H2`, `W6-T2` |
| Unbuilt F20/F23/F24 recorded as future work | `W6-N3` |

## 10. Risks and fallbacks

| Risk | Fallback |
|---|---|
| Plan is filled to capacity, so one sick week breaks it | Apply Section 8 at the Friday checkpoints. Do not add scope. |
| Huy is overloaded in weeks 4 and 5 | Cut F07 (Section 8, step 6) before cutting any offline task. If Huy slips 2 days, Ngọc Anh takes the "update required" screen. |
| Maps or GPS does not work on the team's devices | Decide at the Fri 27/11 GO/NO-GO. Keep manual check-in and place tags. |
| Maps key leaks or billing quota is exceeded | Key restricted to package and SHA-1, kept in `local.properties`. Cache map tiles and requests. Prepare a fallback demo with the status list. |
| WebSocket does not run on Fastify ESM | Polling fallback (Section 8, step 8). Decided by `W1-B3`. |
| Two people change `schema.prisma` at once | One gatekeeper (Ngọc Anh), one migration per PR, rebase before merge. |
| An API change breaks the app | Swagger first, tell the consumer, `oasdiff breaking` in CI from week 5. |
| A Wednesday contract is late | The Android author keeps working on the fake repository. A late contract is raised at the Friday meeting. |
| Demo devices on different networks cannot connect | Staging from week 4 (`W4-N3`), not week 6. |
| The invite link does not open the app | Staging needs a stable HTTPS host so Android can verify the app link. If the host changes (for example a temporary tunnel), the landing page button and the typed code still work. |
| The VPS is a single point of failure | Nightly database and media backup to a second place, a restore tested in `W6-N1`, and a demo fallback on a laptop with `docker compose up` on the local network. |
| The release keystore is lost | Keep it outside git, in a password manager shared by two members. Without it a new APK cannot update the installed one. |
| A release-only bug appears late (shrinking, cleartext, Maps key) | `assembleRelease` runs in CI from week 4 (`W1-T7`). Keep shrinking off unless the release smoke test passes. |
| Estimates are off by 30% | The weekend, reserve rows and the cut order absorb it. Re-estimate at each Monday meeting. |

---

## 11. Deployment: VPS and release APK

One rented VPS serves both staging (from week 4) and the final demo. The app is shipped as a signed release APK. It is not published on Google Play (Section 13: not ready for a public release with children's data).

### 11.1 Decisions before Mon 14/12

| Decision | Recommendation | Owner |
|---|---|---|
| Who pays, and until when | One member pays or the team splits the cost. Keep the VPS until after the defense date (not fixed yet), then take a final backup and cancel. | Team |
| VPS size | 2 vCPU, 2 GB RAM (4 GB is more comfortable), 40 GB SSD, Ubuntu 24.04 LTS, a region close to Vietnam. The API, Postgres and Caddy fit in 2 GB because images are built in CI, not on the VPS. Photos live on the same disk. | Ngọc Anh |
| Domain | Any cheap domain, or a free subdomain from a dynamic-DNS service. It needs a real certificate (Let's Encrypt through Caddy), because Android does not verify app links on a self-signed certificate. | Ngọc Anh |
| Backup place | A second place for the database dump and photos, for example a member's machine or object storage. A backup on the same VPS is not a backup. | Ngọc Anh |

### 11.2 Target layout

```
phone --HTTPS / WSS (443)--> Caddy (automatic TLS) --> api container (port 3000) --> postgres container
                                                                      volumes: pgdata, media
```

- Open ports: 22 (SSH key only), 80 and 443. Postgres is never published outside the compose network.
- GitHub Actions builds the API image on every push to `main` and on `v*` tags and pushes it to GHCR. The VPS runs `docker compose pull && docker compose up -d`.
- Swagger (`/docs`) stays on for the Wednesday contracts, but sits behind basic auth in Caddy.
- The debug build keeps cleartext HTTP for local development. The release build talks only to `https://<domain>/` and `wss://<domain>/` (Section 6.5).

### 11.3 Server checklist (`W4-N2`, `W4-N3`)

- [ ] Non-root deploy user, SSH by key only, root and password login off, `ufw` allowing 22, 80 and 443.
- [ ] Docker with the compose plugin, `restart: unless-stopped` on every service, log rotation on the Docker log driver.
- [ ] Secrets (JWT secret, database password, `MIN_SUPPORTED_APP_VERSION`) only in an env file on the server, mode 600, never in git or in the APK.
- [ ] Caddy proxies REST and WebSocket, and `/.well-known/assetlinks.json` and `/join` are reachable without auth.
- [ ] Nightly `pg_dump` and media copy to the backup place, with a restore tested once (`W6-N1`).
- [ ] An uptime check on `/health`.
- [ ] Smoke check after each deploy: `/health`, register, login.

### 11.4 Release APK checklist (`W6-T4`)

- [ ] Generate the release keystore once. Store it outside git, with a copy in a password manager shared by two members. Losing it means a new APK cannot update the installed one.
- [ ] `release` build type: `API_BASE_URL` is `https://<domain>/`, cleartext is off, `versionCode` and `versionName` are set, and the app sends `X-App-Version` (Section 6.7).
- [ ] The Google Maps key also allows the release SHA-1. Test the map on the release APK, because a wrongly restricted key shows a blank map.
- [ ] Add the release SHA-256 fingerprint to `assetlinks.json` and redeploy (`W6-N1`).
- [ ] `release.yml` builds and signs the APK on a `v*` tag, reading the keystore from encrypted GitHub secrets, and attaches the APK to a GitHub Release. If the repository is private, also share the APK by a link the instructor can open.
- [ ] Install the release APK on at least 2 devices and run demo steps 1 to 10. Install the previous version over it once to prove an update keeps the data.
- [ ] Testers must allow "install unknown apps" for the app that opens the APK. Put this in the demo run instructions (`W6-N2`).

### 11.5 Timeline

| When | What |
|---|---|
| Fri 11/12 | Team decides who pays, the VPS size and the domain (Section 11.1). |
| Mon 14/12 – Tue 15/12 | `W4-N2`: VPS and domain ready. |
| Wed 16/12 – Fri 18/12 | `W4-N3`: deploy pipeline, smoke check. Devices on different networks use this server from now on. |
| Week 5 | `W5-N4`: landing page and `assetlinks.json` with the debug fingerprint. |
| Mon 28/12 – Tue 29/12 | `W6-T4`: release keystore, signed release candidate `v1.0.0-rc1`. |
| Wed 30/12 | `W6-N1`: final deploy and backup restore test. Add the release fingerprint. |
| Thu 31/12 | Tag `v1.0.0`, demo meeting on the release APK and the production server. |
| After the defense | Final backup, then cancel the VPS and the domain. |
