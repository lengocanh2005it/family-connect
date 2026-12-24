# 10.2. Work Plan by Person: 3-Week Build, 1-Week Finish, 1-Week Report (Draft v3)

Detailed breakdown of the team split in [10-team-and-roadmap.md](10-team-and-roadmap.md). It builds on the feature list in [02-feature-catalog.md](02-feature-catalog.md), the API contracts in [07-database-design.md](07-database-design.md) (Section 7.4) and the test plan in [12-test-plan.md](12-test-plan.md).

Every task has an ID, a priority, an estimate in days and its dependencies, so each row can become one GitHub issue.

**What changed from v2.** The team must finish all features by Sunday 13/12/2026, and the report was planned for **Sunday 27/12/2026** (moved on 24/12, see below). The two weeks after the build are for understanding the code, testing, fixing and releasing (week 4), then the report, slides and video (week 5). Because the team works with AI coding agents, the build that v2 spread over five weeks is now planned in three. The scope is the same except for the cuts listed in Section 8. The cost is that every build week is planned at the limit and the cut order is now a daily tool, not an emergency one.

**What changed on 24/12/2026.** The report is now submitted on **Wednesday 30/12/2026**, with Thursday 31/12 as slack. The extra days go to a new release and a small UI pass, so the "no code changes except P0 fixes" rule of week 5 is relaxed until the UI freeze on 27/12 for #402, #410 and #414 only. Testing moved from `rc4` to `rc5` on the same day, so that the group tests the final interface once:

| Date | Work |
|---|---|
| Thu 24/12 | Merge the English/Vietnamese switch (#402), the UI pass (#410) and profile pictures (#414). Tag `v1.0.0-rc4`, `v1.0.0-rc5` and `v1.0.0-rc6`, check the code for hidden bugs, then tag `v1.0.0-rc7` with the fixes |
| Thu 24/12 – Sat 26/12 | Test `rc7` on real phones: T01–T15, the 10 demo steps, install over the previous version. A second person reads the picture access rule of #415 |
| Sun 27/12 | Fix what the tests found. **UI freeze**. Tag `v1.0.0-rc6` if anything changed |
| Mon 28/12 | Test the last release candidate again, record the demo video, take the screenshots for the report and slides |
| Tue 29/12 | Tag `v1.0.0`, final read of the report |
| Wed 30/12 | **Submit** |

## 0. Calendar

| Phase | Week | Dates | Focus |
|---|---|---|---|
| Pre-work | W0 | Sat 21/11 – Sun 22/11 | CI, pre-commit hook, toolchains. Optional but recommended. |
| **Build** | W1 | Mon 23/11 – Sun 29/11 | Foundation, Auth, Family, Location backend, feasibility (GO/NO-GO Fri 27/11) |
| **Build** | W2 | Mon 30/11 – Sun 06/12 | Map, sharing, Moments, chat, QR invite, staging server |
| **Build** | W3 | Mon 07/12 – Sun 13/12 | Offline, privacy, saved places, check-in, notifications, polish. **Feature freeze Sun 13/12.** |
| **Understand, test, fix, release** | W4 | Mon 14/12 – Sun 20/12 | Code walkthroughs (written as report chapters), bug bash, device tests, T01–T15, final deploy, tag `v1.0.0`. **Code freeze Fri 18/12.** |
| **Report** | W5 | Mon 21/12 – Wed 30/12 | Report, slides, demo video, rehearsal. **Submit Wed 30/12; Thu 31/12 is slack.** |
| Buffer | W6 | Fri 01/01/2027 – Sun 03/01/2027 | Not planned. Defense preparation. |

The report date is 30/12. The defense date is not confirmed. With only one week for the report, the walkthrough notes of week 4 must be written as report chapters, and a slip in week 4 comes straight out of the report week (Section 10).

## 1. Roles

| Member | Strength | Backend | Android | Also owns |
|---|---|---|---|---|
| **Huy** | Mobile | Reactions (F14), 0.5 day only | App core (build, DI, network, session), permissions (F04), map and sharing (F05–F07), Create Moment (F12–F13), offline: Room, drafts, outbox, WorkManager (F21), adaptive policy plug-in (F29). About 54% of all Android work. | Reviews every Android PR |
| **Ngọc Anh** | Backend | Owner of `schema.prisma` and `shared/`, Auth and profile (F01), Family + Invite (F02–F03), revocation and privacy (F22), rate limit, retention, invite preview and landing page | Family + QR screen, invite link handling, Settings/Privacy screen, comments + reaction bar, edit/delete post, "update required" screen | VPS and deploy pipeline, authorization review, SRS/ERD sync, pre-commit hook |
| **Tuấn Anh** | Backend | Location (F06–F10) including saved places and check-in, Moments (F11–F14) including photo storage, EXIF stripping, comments | Feed screen, Saved places and Check-in screens, location snapshot in chat, Context screen (F28), adaptive policy (F29) | Android CI, release APK, OS-limits report, demo seed data |
| **Văn Bảo** | Backend | Chat, DM, attachments (F16–F18), WebSocket gateway, notifications (F19), cursor sync, idempotency audit, minimum app version (`426`) | Login/Register, chat + DM screens, WebSocket client, Inbox screen, photo in chat | e2e and security test suite, backend CI, T01–T15 run |

Huy's Android share is lower than in v2 (54% instead of 59%) on purpose. With three build weeks, Huy cannot be the only person writing screens, so the template screen (`W1-H3`) is the first thing he delivers.

To swap people between the three backend roles, change the names in the table and in the task IDs. Section 7 shows the resulting workload.

## 2. Working rules

**Flow**
- **Backend goes first, and contracts go before code.** The contract deadlines are in Section 4. A contract is the Swagger (`/docs`) description of the endpoints, with DTOs and error codes. Until the backend is merged, the Android author builds against a fake repository (a Retrofit interface plus an in-memory fake) so nobody waits.
- **Contract changes.** Update Swagger first, then tell the consumer. Kotlin DTOs must match OpenAPI (Section 6.2).
- **Done means:** merged, tests green in CI, Swagger updated, issue closed. For an endpoint, "tests" includes the outsider test below.
- **Security is mandatory.** Every sensitive endpoint has an e2e test "an outsider from another family gets 404" (Section 12.2). Văn Bảo builds the helpers (`W1-B1`) and the route-coverage check (`W2-B5`). Whoever writes the endpoint writes the test.
- **Feature freeze: Sunday 13/12.** After that, only bug fixes, tests and release work. **Code freeze: Friday 18/12**, after `v1.0.0` is tagged. After that, only P0 fixes that the whole team agrees on. Stretch features F25–F27 are not scheduled.

**Code ownership**
- **`api/prisma/schema.prisma` has one gatekeeper: Ngọc Anh.** Each module owner adds their own models in their own PR, with one migration per PR named `YYYYMMDD_<module>_<change>`. Never edit a migration that is already merged. Rebase on `main` before merging a schema PR.
- **Cross-module calls go through application ports** (Section 6.6), never by importing another module's infrastructure. There is no event bus in the MVP. Example: removing a member (`W2-N5`) calls ports that the location and chat modules implement.
- **Android screens written by backend members** copy the template from `W1-H3` (ViewModel + StateFlow + sealed UI state). Huy reviews every Android PR within 1 working day. If more than 3 Android PRs wait for Huy, a backend member who has written Android code reviews the rest.
- **Every Android ViewModel with logic has a unit test** (fake repository + Turbine). Android CI (`W1-T5`) runs lint and unit tests on every PR.
- **New dependencies** start on the current stable major (Section 6.5) and the PR states why the dependency is needed.

**Working with AI agents** (all four members use them)
- **One task, one branch, one PR.** Run each agent in its own git worktree or branch so parallel agents never edit the same checkout. Keep a PR under about 400 changed lines. Split larger work.
- **Give the agent the contract, not a guess.** The prompt links the task row, the spec (`F`-number) and the contract. The agent runs `bun run lint` and the tests before it opens a PR. CI is the final judge, not the agent's report.
- **Labels follow the task.** A task with a clear spec and tests is `ready-for-agent`. A task marked **[human]** needs a person at a device, an account, a shop or a keystore, and is `ready-for-human`.
- **Humans must read the security-critical code.** Auth, `FamilyAccessPolicy`, invite claim, revocation, media access, WebSocket rooms, idempotency, token refresh and secrets are reviewed line by line by a second person, never merged on a green CI alone.
- **A security test must be able to fail.** For every outsider or revocation test, the reviewer breaks the rule once (for example, removes the membership check) and confirms the test goes red. An agent-written test that passes on broken code is worthless.
- **Check what the agent claims.** Library versions, API names and Android permission rules are verified against the official documentation or by building. Do not accept a version number or an API from memory.
- **No secrets and no real data in prompts.** The Maps key, JWT secret, database password and release keystore are never pasted into an agent. Use test accounts and synthetic coordinates only (Section 13).
- **The author can explain the PR.** In week 4 each member explains their module to the team and is questioned (`W4-H1`, `W4-N1`, `W4-T1`, `W4-B1`). Code that nobody can explain is simplified or rewritten, because the instructor will ask.

**Process**
- **One GitHub issue per task row**, titled `[ID] title`, with the label from the rule above. One parent issue per week. Each PR links to its issue.
- **Meetings:** Monday fixes the week's tasks (30 minutes). A 10-minute written stand-up in the team chat every working day (done, next, blocked). Wednesday is the contract check. Friday is the demo of the week's "Done when" and the checkpoint of Section 8.
- **Start date: Monday 23/11/2026.** Each week runs Monday to Sunday. Saturday and Sunday are not planned; they absorb overflow.

## 3. Priorities, estimates and capacity

| Term | Meaning |
|---|---|
| **P0** | Needed for the demo and the Definition of Done. Never cut. |
| **P1** | Planned and valuable. Cut in the order of Section 8 if the team is behind. |
| **P2** | Stretch. Starts only when every P0/P1 task is done and no P0/P1 bug is open. |
| **Days** | Baseline days: one focused working day of one person **without** an AI agent, in steps of 0.25. Includes the unit and e2e tests of that task and rework after review. Expect an error of about 30%. |
| **Needs** | Task IDs or contracts that must exist before the task can finish. `–` means none. |
| **[human]** | Needs a person at a device, an account, a shop or a keystore. Counted 1 to 1 in real time. |

**Capacity.**
- Build weeks (W1–W3): one person has 5 working days, and meetings and review take 0.5, so **4.5 real days** are plannable. The plan assumes that AI agents make implementation work **1.67 times** faster than the baseline, so up to **7.5 baseline days** fit in a week. The check for each person and week is `[human] days + agent days / 1.67 <= 4.5`. All weeks in Section 5 pass this check.
- **The 1.67 factor is an assumption, not a measurement.** It is checked at the Friday 27/11 checkpoint (Section 8). Reading and understanding code, device testing and report writing do not get the factor.
- Weeks W4 and W5: 1 baseline day per real day, **4.5** per week. Week W6 is not planned.
- Planned build load is 21.5 to 21.75 baseline days per person out of 22.5, so each person has about 1 day of slack in the whole build. The weekend, the Monday and Tuesday of W4, and the cut order absorb the rest. A slip beyond that reduces the report week.

## 4. Contracts between people

| Contract | Backend owner | Consumers | Deadline |
|---|---|---|---|
| Auth (register, login, refresh, logout, error JSON shape) | Ngọc Anh | Huy, Văn Bảo (Login screen) | Tue 24/11 |
| Family / Invite / Membership | Ngọc Anh | Huy (map, recipients), Ngọc Anh (Family screen) | Wed 25/11 |
| ShareSession / LocationSample / freshness | Tuấn Anh | Huy | Wed 25/11 |
| Conversation / Message / attachments | Văn Bảo | Văn Bảo (chat screens), Tuấn Anh (snapshot) | Fri 27/11 |
| Moment / Media / Comment | Tuấn Anh | Huy (create), Tuấn Anh (feed), Ngọc Anh (comments UI) | Wed 02/12 |
| WebSocket hints | Văn Bảo | Văn Bảo (client) | Wed 02/12 |
| Saved place / Check-in | Tuấn Anh | Tuấn Anh (screens), Văn Bảo (notifications) | Wed 02/12 |
| `NotificationPort` | Văn Bảo | Tuấn Anh, Ngọc Anh (emit events) | Wed 02/12 |
| Reaction | Huy | Ngọc Anh (reaction bar) | Mon 07/12 |
| Notification API | Văn Bảo | Văn Bảo (Inbox) | Wed 09/12 |
| Cursor sync, Idempotency-Key, `426` | Văn Bảo | Huy, Ngọc Anh (update screen) | Wed 09/12 |

---

## 5. Plan by week

### Week 0 – Pre-work (Sat 21/11 – Sun 22/11/2026)

Not counted in the capacity. If a task is not done by Sunday, it becomes a Monday task and uses the slack.

| ID | Pri | Days | Owner | Task |
|---|---|---|---|---|
| W0-B1 | P0 | 0.5 | Văn Bảo | `.github/workflows/api.yml`: bun install, lint (including the boundary rules), unit tests and build on every PR and every push to `main`. The e2e step is added by `W1-B1`. |
| W0-N1 | P1 | 0.5 | Ngọc Anh | Husky and lint-staged inside `api/` only: `eslint --fix` and `prettier --write` on staged `api/**/*.{ts,json}`. No typecheck or tests in the hook, because CI runs them and slow hooks get bypassed with `--no-verify`. Add a `typecheck` script (`tsc --noEmit`) for CI. Do not run Prettier on `docs/`. |
| W0-N2 | P0 | 0.25 | Repo owner **[human]** | Branch protection on `main`: PR required, CI green, 1 review. After this, docs commits also go through a PR. |
| W0-ALL | P0 | 0.5 each | Everyone **[human]** | Toolchain: Android Studio with JDK 17, bun, Node 22, Docker. Clone the repo, run the API (`bun run start:dev`) and the app. Read `AGENTS.md` and Section 2. Set up your AI agent with the repo rules. |

---

### Week 1 – Foundation, backend core, feasibility (Mon 23/11 – Sun 29/11/2026)

**Goal:** the app builds and runs on a real device with a GPS fix. Auth, Family, Invite and the location-sharing backend work with tests. CI is green. The VPS is bought.

**Huy** (6.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-H1 | P0 | 1.0 | – | Build `app/` for the first time (JDK 17, Gradle sync). Verify and fix every version in `app/gradle/libs.versions.toml` against the official release pages. Run on an emulator and one real device. |
| W1-H2 | P0 | 1.0 | H1 | App skeleton: Hilt, Navigation Compose with an auth gate (logged out goes to Login), Material 3 theme, packages `auth/ family/ map/ moments/ chat/ core/`. |
| W1-H3 | P0 | 1.0 | H2 | **Template screen** for the other three to copy (merge by Wed 25/11): ViewModel + StateFlow + sealed UI state (Loading, Content, Empty, Error), repository interface with a fake, one ViewModel unit test. Add test dependencies to the version catalog (JUnit, MockK, Turbine, coroutines-test). Add a short "how to add a screen" note to `app/README.md`. |
| W1-H4 | P0 | 1.5 | H2, N3 (Tue 24/11) | `core/network` and session: Retrofit + OkHttp + kotlinx.serialization, `Authorization` interceptor, API error model for the server's error JSON, `BuildConfig.API_BASE_URL`, `TokenStore` on DataStore, refresh on 401 with a single flight (concurrent 401s trigger one refresh), log out when the refresh fails, auto login on app start. |
| W1-H5 | P0 | 1.5 | H1 | **[human] Real-device PoC (GO/NO-GO).** Create a Google Maps API key restricted to the package name and SHA-1, keep it in `local.properties` (never in git). Show a map with `maps-compose`. Get a fix with `FusedLocationProviderClient` and a timeout (Precise and Approximate). Pick a photo with the Photo Picker. Run on at least 2 team devices. Write PoC notes: device, Android version, time to fix, accuracy, problems. The notes feed the OS-limits report (`W5-T1`). |
| W1-H6 | P0 | 0.5 | – | Review Android PRs (CI, template users). |

**Ngọc Anh** (7.0 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-N1 | P0 | 1.0 | – | Prisma: install, schema v0 (`profiles`, `refresh_tokens`, `families`, `family_members`, `family_invites` using the names in Section 7.2), first migration, `DATABASE_URL`, Postgres service in `docker-compose.yml` (check what exists first), a `db:migrate` script. Merge by Mon 23/11 evening, because every other backend task needs it. |
| W1-N2 | P0 | 1.0 | – | `shared/`: `Clock`, `IdGenerator`, `TransactionRunner` (Prisma `$transaction`), `DomainError` base and the first errors, exception filter mapping to 403/404/409/410 with one JSON shape `{ code, message }`. In `main.ts`: global prefix `/v1` (`/health` stays unversioned) and a whitelisting `ValidationPipe`. Boundary lint passes. |
| W1-N3 | P0 | 0.5 | – | **Auth contract by Tue 24/11:** Swagger DTOs for register, login, refresh, logout, and the error JSON shape. |
| W1-N4 | P0 | 1.5 | N1, N2, N3 | Auth implementation: register, login, refresh (rotate on use, store only the hash), logout (revoke), argon2, `JwtAuthGuard`. Exempt refresh and logout in `MinAppVersionGuard` and test with `MIN_SUPPORTED_APP_VERSION` enabled. Use-case unit tests with in-memory fakes. A second member reads this code line by line. |
| W1-N5 | P0 | 0.5 | N1, N2 | `FamilyAccessPolicy` (membership check) and a sample `GET /families/:id` that returns 404 to outsiders. |
| W1-N6 | P0 | 1.0 | N4, N5 | F02: `POST /families` (idempotent by `requestId`, creates the OWNER in one transaction and enforces one active Family per Profile), `GET /families` (zero or one active Family), `GET /families/:id/members`. Family contract by Wed 25/11. |
| W1-N7 | P0 | 0.5 | N4 | F01 profile: `GET /me`, `PATCH /me` (display name; email cannot be changed). Owner only. |
| W1-N8 | P0 | 0.5 | N6 | F03: `POST /families/:id/invites`. OWNER only, random token, only the hash is stored, TTL with a server-side cap. |
| W1-N9 | P1 | 0.5 | – | **[human] VPS and domain** (Section 11.1): decide who pays, buy the VPS and the domain by Wed 25/11, point DNS, create a non-root deploy user, SSH by key only, root and password login off, `ufw` allowing 22, 80 and 443, install Docker with the compose plugin. |

Review W1-N4 commits in this order: Auth Session migration and persistence, use cases with unit tests, then HTTP controllers and shared session verification. The combined PR enables the four Auth endpoints together, requires `JWT_SECRET` at startup, and verifies the mounted API and session guarantees against real PostgreSQL. Keep the controller switch, generated contract, fixture updates and end-to-end tests together so the API only issues credentials once revocation is enforced.

**Tuấn Anh** (7.0 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-T1 | P0 | 1.0 | – | Location domain in `modules/location/domain`: `ShareSession.isActive(now)` and `LocationFreshness` (FRESH, STALE, UNKNOWN, SHARING_OFF, plus the ACCURACY_LOW flag) per Section 6.4. Pure TypeScript. |
| W1-T2 | P0 | 0.5 | T1 | Unit tests with a fake `Clock`: the 2-minute boundary, expired and revoked shares, accuracy 100 m, implausible client timestamp. |
| W1-T3 | P0 | 0.5 | W1-N1 | Prisma PR for `location_shares`, `location_share_recipients`, `location_samples` (Section 7.2 names). Ngọc Anh reviews as schema gatekeeper. |
| W1-T4 | P0 | 0.5 | – | **Location contract by Wed 25/11:** Swagger DTOs for `POST /shares`, `PATCH /shares/:id`, `PUT /shares/:id/location`, `POST /shares/:id/stop`, `GET /families/:id/locations`. |
| W1-T5 | P0 | 0.5 | H1 | **Android CI:** `.github/workflows/android.yml` running `assembleDebug`, `lint` and `testDebugUnitTest` with a Gradle cache. Add `assembleRelease` once the release build type exists (`W4-T2`), so release-only problems such as shrinking and cleartext rules show up early. |
| W1-T6 | P0 | 0.5 | T3, N5 | `POST /shares`: shares only the caller's own location, recipients are the whole family or a list, `commandId` makes it idempotent, and a new share requires a future expiry that the server preserves. |
| W1-T7 | P0 | 1.0 | T6 | `PUT /shares/:id/location`: reject revoked or expired shares, dedup by `client_sample_id`, an older `seq` never overwrites a newer sample, `received_at` from the server clock, validate coordinates and accuracy. |
| W1-T8 | P0 | 0.5 | T6 | `POST /shares/:id/stop`: idempotent. |
| W1-T9 | P0 | 1.0 | T7 | `GET /families/:id/locations`: recipient filter inside the use case, returns freshness, accuracy, `captured_at`, `received_at`. |
| W1-T10 | P0 | 1.0 | T6–T9, W1-B1 | e2e: T02, T03, T12, forged owner, a revoked member with the old `share_id`, duplicate sample, out-of-order `seq`. |

**Văn Bảo** (6.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W1-B1 | P0 | 1.5 | W1-N1 | e2e skeleton on a real Postgres: reset the DB between tests, helpers `createUser()`, `createFamily()` (inserts through Prisma), `loginAs()` (needs `W1-N4`), `expectOutsider404()`. Add the e2e step with a Postgres service to `api.yml`. |
| W1-B2 | P0 | 0.5 | B1, W1-N5 | First cross-family test: a user from family B calls `GET /families/:id` of family A and gets 404. |
| W1-B3 | P1 | 1.0 | – | WebSocket spike: `@nestjs/websockets` with `ws` on Fastify in ESM, JWT in the handshake, one echo hint. Write a short finding: works or not. If not, the polling fallback in Section 8 applies. |
| W1-B4 | P0 | 0.5 | W1-N1 | Prisma PR for `conversations`, `conversation_members`, `messages` with `UNIQUE(sender_id, client_message_id)`. **Conversation contract by Fri 27/11.** |
| W1-B5 | P0 | 2.0 | B4, W1-N5 | Chat backend (F16): the group conversation is created on first access (`get-or-create`, unique per family). `POST /conversations/:id/messages` with `clientMessageId`, sender taken from the JWT. `GET /conversations/:id/messages` with cursor pagination. Membership checked in the use case. |
| W1-B6 | P0 | 0.5 | B5 | e2e: T13 (same `clientMessageId` twice gives one row), a forged `sender_id` is ignored. |
| W1-B7 | P0 | 0.5 | – | Write the agent rules of Section 2 into `AGENTS.md` and add a PR template with the checklist: Swagger updated, outsider test added, tests green, "I can explain this change". |

**Done when:** GPS works on at least 2 team devices. Two accounts register and log in through the API, create a family, join it with an invite and the outsider test passes. A share can be started, updated, read by a family member and stopped through the API. CI is green for the API and the Android app. The VPS exists.
**GO/NO-GO and checkpoint (Fri 27/11):** based on `W1-H5` and `W1-B3`. If Maps or GPS does not work on the team's devices, drop the advanced GPS features and keep manual check-in and place tags. If WebSocket does not work, use the polling fallback in Section 8. Compare the done baseline days with the planned 27.0 (Section 3: the 1.67 factor).

---

### Week 2 – Map, sharing, Moments, chat (Mon 30/11 – Sun 06/12/2026)

**Goal:** two devices are in one family through a QR code. Device A shares a location and device B sees it. A posts a photo, B sees it. A and B chat. The staging server runs.

**Huy** (7.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-H1 | P0 | 1.5 | W1-H4, W1-T9, W1-N6 | Map screen (F05): member markers, accuracy circle, freshness badge taken from the server's `freshness` field (never the phone clock), member card (name, last update, accuracy), fallback status list when Maps fails. |
| W2-H2 | P0 | 1.0 | W1-T7, W1-T8 | Share on/off (F06): share sheet (whole family, duration), one fix with a timeout, `POST /shares` with `commandId`, `PUT /shares/:id/location` with `sampleId` and `seq`, Stop button always visible, handle denied, timeout, duplicate. |
| W2-H3 | P0 | 0.5 | H2, W2-T1 | Recipient picker: whole family or specific members, wired to `POST /shares` and `PATCH /shares/:id`. |
| W2-H4 | P1 | 2.0 | Moment contract (Wed 02/12) | Create Moment screen (F12, F13): Photo Picker, client-side downscale (longest side 1920 px, JPEG quality about 80), upload with progress and retry, caption, optional place (manual pick or current location, never on by default), time (defaults to now, editable), one `requestId` per submit so a double tap creates one post. Start with a fake API until Wednesday. |
| W2-H5 | P0 | 1.5 | W1-H4 | Room foundation (F21): database, `cached_family_members`, `cached_messages`, `cached_moments`, `sync_metadata`. Repositories read the cache first and then refresh. TTL. Purge on logout and on removal. |
| W2-H6 | P0 | 0.5 | W1-H3 | F04 permission onboarding (do this first on Monday): explain before asking, handle Precise and Approximate, on permanent denial open Settings once (no loop), chat and feed stay usable. |
| W2-H7 | P0 | 0.5 | – | Review Android PRs (Login, Family, Feed, chat). |

**Ngọc Anh** (7.0 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-N1 | P0 | 1.0 | W1-N8 | `POST /invites/claim`: one transaction, safe against replay and two concurrent claims, idempotent for the same user, reactivates an inactive prior membership as `MEMBER`, rejects another active Family with `409 ALREADY_IN_FAMILY`, expired or used token returns 410 or 409, the raw token is never logged (T01). Read line by line by a second person. |
| W2-N2 | P0 | 0.5 | N1 | e2e: expired, used, replayed and racing tokens never create a second membership. Outsider gets 404 on the member list. |
| W2-N3 | P0 | 1.5 | W1-N6, W1-N8, W1-H3, N1 | Android: deliver the zero-or-one Family view, creation and member roles (#18), hiding Create and Join when a Family exists. Then add Owner invites, token QR generation with ZXing, scan with `play-services-code-scanner`, manual entry and explicit join confirmation (#19). Create and claim open the Family returned by the API, and `ALREADY_IN_FAMILY` refreshes the Family state. Family selection is scoped to these screens. Map and sharing integration belong to W2-H1–H3. Family name preview and invite links come in W3-N5 and W3-N7. |
| W2-N4 | P0 | 1.0 | W1-N6 | F02 leave and ownership: `POST /families/:id/leave`. The OWNER must first `POST /families/:id/transfer-ownership` or dissolve the family. All transactional. |
| W2-N5 | P0 | 1.0 | W1-T8, W1-B5 | Remove member (OWNER) and revocation (T10): the membership becomes inactive, the user's active shares are stopped, the user is removed as a recipient and leaves the conversations (`left_at`). Agree the ports with Tuấn Anh and Văn Bảo on Monday. Applies to leave and remove. Read line by line by a second person. |
| W2-N6 | P1 | 1.5 | W1-N9, W0-B1 | **Deploy pipeline** (Section 11): production compose file (`api`, `postgres`, `caddy`), Caddy with automatic HTTPS and WebSocket upgrade, `/docs` behind basic auth, secrets only in a server-side env file (JWT secret, DB password), volumes for Postgres and media, images built in CI and pushed to GHCR, nightly `pg_dump` and media copy, `restart: unless-stopped`, an uptime check on `/health`, a smoke check of register and login. **Target: Wed 02/12**, so devices on different networks can use staging in week 3. |
| W2-N7 | P1 | 0.5 | W1-N4 | Rate limit login and invite claim (per IP and per account) and tests. |

W2-N7 policy defaults are `POST /v1/auth/login` by IP at 20 requests per 5 minutes and normalized email at 10 per 15 minutes; `POST /v1/auth/register` by IP at 10 per hour; and JWT-protected `POST /v1/invites/claim` by IP at 20 and authenticated Profile ID at 10 per 15 minutes. IPv4 keys use the individual address and IPv6 keys use the `/64` prefix. Each request that reaches a route is counted before DTO validation, including successful requests and invalid DTOs. The N+1 attempt returns `429`; retries during an active block do not advance or extend that bucket. Evaluate every applicable bucket on each request, recording it when it is not already blocked, then reject if any bucket is blocked. When multiple policies block a request, `Retry-After` is the longest remaining block in whole seconds, rounded up. The IP policy runs before authentication and the Profile policy after JWT authentication. The email key uses the same trim-and-lowercase normalization as the auth DTO. Malformed JSON rejected before route processing has no email or Profile key. Configure limits with `RATE_LIMIT_<POLICY>=LIMIT/SECONDS` using these defaults: `RATE_LIMIT_LOGIN_IP=20/300`, `RATE_LIMIT_LOGIN_EMAIL=10/900`, `RATE_LIMIT_REGISTER_IP=10/3600`, `RATE_LIMIT_INVITE_CLAIM_IP=20/900` and `RATE_LIMIT_INVITE_CLAIM_PROFILE=10/900`. Invalid or non-positive limits fail startup. `TRUST_PROXY` is a comma-separated list of IPs or CIDRs; an empty value trusts no forwarded headers, while `true`, hop counts and invalid addresses fail startup. Production must set it to the actual Caddy source IP or a dedicated proxy-network CIDR, and must not publish the API port outside that network. Determine the concrete value in W2-N6 when the production Compose network is defined. Counters are in memory for the planned single API process, so a process restart resets them and multiple API processes require shared counters.

**Tuấn Anh** (7.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-T1 | P1 | 0.5 | W1-T6 | `PATCH /shares/:id`: change recipients. A removed recipient loses access immediately. |
| W2-T2 | P1 | 1.5 | – | Photo storage backend: `POST /families/:id/media` (multipart), hard size cap (10 MB), jpeg/png/webp checked by magic bytes, random file names on a local volume, `GET /media/:id` streams only after a membership check (404 for outsiders), no static or public path. |
| W2-T3 | P1 | 0.5 | T2 | Strip EXIF and GPS tags on upload by re-encoding (choose the image library under the dependency policy). A test proves the GPS tags are gone (Section 13). |
| W2-T4 | P1 | 1.5 | T2 | Moments backend: `POST /families/:id/moments` (`requestId` idempotent, media refs, optional place and `moment_at`), `PATCH`, `DELETE` (soft), `GET /families/:id/moments` with a cursor. **Moment contract by Wed 02/12.** |
| W2-T5 | P1 | 1.0 | T4 | Comments backend (F14): add, edit, delete own (soft), paginated list, outsider 404. Calls `NotificationPort` once `W2-B7` exists. |
| W2-T6 | P1 | 1.0 | T2–T5, W1-B1 | e2e: T08 post part, an outsider cannot list or read a post or photo, a photo without membership gets 404, duplicate `requestId`, oversize and wrong type rejected, EXIF test. |
| W2-T7 | P1 | 1.5 | T4, W1-H3 | Android Feed screen (F11): cursor pagination, empty/loading/error states, Coil with the auth header, post detail, deleted post and broken image handled. |

**Văn Bảo** (7.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W2-B1 | P0 | 1.0 | W1-H4, W1-N4 | Android Login and Register screens on the template. Field validation, error mapping (duplicate email, wrong credentials). Do this first on Monday, because every device test needs it. |
| W2-B2 | P1 | 1.5 | W1-B3 | WebSocket gateway: JWT on handshake, rooms per family and conversation joined only after a membership check, hints carry ids only (`message.created`, `location.updated`, `moment.created`, `notification.created`), nothing sensitive in the payload, the socket leaves a room when membership ends. **Hint contract by Wed 02/12.** |
| W2-B3 | P1 | 1.0 | W1-B5 | DM backend (F17): get-or-create with a unique `direct_pair_key` (sorted user ids), safe against both users creating at once, both must be active members. |
| W2-B4 | P1 | 1.0 | W2-T2 | Message types (F18 backend): photo (media id) and location snapshot (lat, lon, accuracy, `captured_at`, immutable, never updated afterwards). |
| W2-B5 | P0 | 1.0 | W1-B1 | Security regression suite v1: a parameterized outsider test over every registered route (guessed `family_id`, `share_id`, `conversation_id`). CI fails when a new route has no entry (T12). |
| W2-B6 | P0 | 1.5 | W1-B5, W2-B1 | Android chat: group chat (P0) and DM list and thread (P1), send with `clientMessageId`, optimistic pending state, pagination, merge out-of-order messages by server id and time. |
| W2-B7 | P1 | 0.5 | W1-B4 | `NotificationPort`, the `notifications` table with a dedup key (recipient, event type, entity) and the event type list. Published by Wed 02/12, so other modules can call it. |

**Done when:** two devices are in one family through the QR. Device A shares a location and device B sees it with timestamp and accuracy. A posts a photo with a place tag and B sees it in the feed. A and B chat, with no duplicate. An outsider is blocked on every route so far. A removed member loses access at once (T10). The staging server answers over HTTPS.
**Checkpoint (Fri 04/12):** compare the done baseline days with the planned 29.5 and apply Section 8 if the done share is below 80%.

---

### Week 3 – Offline, privacy, places, notifications (Mon 07/12 – Sun 13/12/2026)

**Goal:** everything in the Definition of Done exists. **Feature freeze on Sunday 13/12.** Saturday and Sunday are slack for the last merge.

**Huy** (7.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-H1 | P0 | 2.0 | W2-H5 | Outbox and WorkManager (F21): `sync_outbox` (idempotency key, `attempt_count`, backoff, error), states `QUEUED/SENDING/SENT/FAILED`, supports text messages, posts (check that the photo file still exists) and check-ins. Retries reuse the same `clientMessageId` or `requestId`. Cleared on logout and removal. Nothing is re-sent after a revoke (T05, T06). |
| W3-H2 | P0 | 0.5 | H1 | Drafts: `moment_drafts` and one message draft per conversation, restored after process death. |
| W3-H3 | P0 | 0.5 | W2-H5 | Stale and offline UI: offline banner, age of the last update on markers (never "live"), pending and failed chips, retry button. |
| W3-H4 | P0 | 0.5 | W3-T8, W3-B6 | Revoked location permission recovery (T04), state restored after restart, logging in on a new device does not turn an old share back on (T11) by reconciling `local_share_state` with the server. Uses the cursor sync if it is merged by Wed 09/12, otherwise a full refetch. |
| W3-H5 | P1 | 1.5 | W2-H2 | F07 session: 15/30/60 minutes, periodic updates only while the app is in the foreground (interval plus significant change), stop at expiry (the server checks too), a banner when the app goes to the background saying updates may stop. The interval comes from an `UpdatePolicy` interface with a fixed 30-second default, replaced by `W3-T7`. |
| W3-H6 | P1 | 0.5 | W2-T4 | **Backend:** reactions (F14): `PUT /moments/:id/reaction` (add or change), `DELETE` (remove), one reaction per user per moment, counts in the feed DTO, cross-family e2e test. Lives in the `moments` module in separate files. Tuấn Anh reviews. **Reaction contract by Mon 07/12.** |
| W3-H7 | P1 | 0.5 | W3-H5, W3-T7 | Plug `UpdatePolicy` into the F07 loop. Count sends against a fixed 30-second baseline and keep the log for the OS-limits report. |
| W3-H8 | P0 | 0.5 | – | Review Android PRs (the heaviest review week: Inbox, Saved places, Check-in, invite link, Settings). |
| W3-H9 | P0 | 1.0 | – | Reserve for integration bugs. |

**Ngọc Anh** (7.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-N1 | P0 | 1.0 | W2-N5 | F22 backend: `GET /me/privacy` (my active shares, who can see my location) and `POST /me/deletion-requests` (stores the request only; the UI says it is processed manually). |
| W3-N2 | P0 | 1.0 | N1, W1-N7 | Android Settings/Privacy screen: edit name, who can see my location, stop all sharing, leave family (with the owner flow), request data deletion, log out. |
| W3-N3 | P1 | 1.0 | W1-T7 | Retention job (Section 7.5): delete `location_samples` older than 24 hours, clean expired shares, tested with a fake `Clock`. |
| W3-N4 | P1 | 0.5 | W2-T2 | Orphan media cleanup (F12): media never attached to a moment after a set time is deleted. Job and test. |
| W3-N5 | P1 | 0.5 | W1-N8 | Invite preview backend: `POST /invites/preview` takes the token in the body and returns the family name, inviter name and expiry only when the invite is valid. Rate limited like claim. Never logs the token. |
| W3-N6 | P1 | 0.5 | W2-N6 | **Invite link landing page.** The link is `https://<domain>/join#<code>`. The code sits in the URL fragment, so the server, its access logs and chat link-preview bots never see it. The API serves a small static page at `/join` (unversioned, public). Its script reads the fragment, shows the code, and offers a button that opens `familyconnect://join?code=...`. The API also serves `/.well-known/assetlinks.json` with the debug SHA-256 fingerprint (the release fingerprint is added in `W4-N4`) so Android verifies the app link. These two routes are the only public routes besides `/health`. |
| W3-N7 | P1 | 1.0 | N5, N6, W2-N3 | **Android invite links and confirmation.** Intent filters for the verified `https` link (`autoVerify`) and the `familyconnect://join` scheme. Read the code from the fragment or the query. Keep a pending link code across login and register and clear it on logout. Use W3-N5 to show the Family name before confirmation for QR, manual entry and links. Join only after an explicit tap. A "Share invite" button on the QR screen sends the link and the code as text. ViewModel unit test for the pending-code flow. |
| W3-N8 | P1 | 1.0 | W2-T5, W3-H6 | Android: comments sheet (add, edit, delete own) and reaction bar with counts. Optimistic update with rollback. |
| W3-N9 | P1 | 0.5 | W2-H4, W2-T4 | Android: edit and delete your own post (reuses the Create Moment screen, confirm before delete). |
| W3-N10 | P1 | 0.5 | W3-B7 | Android: "update required" screen on `426 APP_UPDATE_REQUIRED`. The app sends `X-Client-Platform: android` and `X-Client-Version: <versionName>`. Cached data stays readable. |

**Tuấn Anh** (7.25 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-T1 | P1 | 1.5 | W1-T3 | Saved places backend (F08): CRUD, visibility `PRIVATE` or `SHARED` (a private place is visible only to its creator), pick-on-map needs no GPS, duplicate and coordinate validation, cross-family tests. |
| W3-T2 | P1 | 1.0 | T1 | Check-in backend (F09): `POST /families/:id/checkins` (`requestId`, IN or OUT, source `MANUAL`). `VERIFIED` only when the server's distance check on the submitted fix passes and accuracy is good enough, otherwise `UNVERIFIED`. The client cannot set it. Paginated timeline. Double check-in handled. Calls `NotificationPort`. |
| W3-T3 | P1 | 1.0 | T1, W1-H3 | Android Saved places screen: list, add by picking on the map (no GPS needed), name, visibility, delete. |
| W3-T4 | P1 | 1.0 | T2 | Android Check-in / Check-out screen and timeline. Shows the `MANUAL` and `UNVERIFIED` labels honestly (T07). |
| W3-T5 | P1 | 0.5 | W2-B4, W2-B6 | Android: send a location snapshot in chat (preview, send) and open it on the map (T09). Reuses Văn Bảo's chat screen and Huy's map. |
| W3-T6 | P1 | 0.5 | T1, T2 | e2e: T07 backend part, check-in idempotency, a private place is hidden from other members. |
| W3-T7 | P1 | 0.5 | W3-H5 interface | **Adaptive update policy (F29):** a pure Kotlin `UpdatePolicy(speed, batteryPct, accuracy)` that returns the interval between two sends. Proposed values for testing: moving 15 s, default 30 s, stationary or battery below 15% 90 s. The interval never exceeds 90 s, so the receiver still sees FRESH (limit 2 minutes, Section 6.4). Speed comes from the fused location fix and battery from `BatteryManager`, so no new permission. Unit tests: boundaries, GPS jitter while stationary, missing speed falls back to the default, poor accuracy never speeds it up. Merge by Tue 08/12. |
| W3-T8 | P0 | 0.5 | W1-T7 | Location edge cases: T14 (low accuracy never concludes "arrived"), T15 (the share expires on the server with no app signal), T11 backend (a new login does not reactivate a stopped share). |
| W3-T9 | P1 | 0.75 | W3-H1, W3-H5 | **Context screen (F28)** under Settings: network state, location permission, last fix accuracy and age, own share state, server freshness, outbox counts by state, current interval and its reason, and capture-to-receive-to-render latency of the last samples (server `received_at`). Reads the real components, not fake data. A "copy log" action exports JSON without coordinates. Huy reviews. Do this in the second half of the week. |

**Văn Bảo** (7.5 baseline days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W3-B1 | P1 | 1.5 | W2-B7, W2-T5, W3-T2 | Notifications backend (F19): `GET /notifications` with a cursor, mark read, mark all read, unread count. Event types: `MEMBER_JOINED`, `COMMENT_ADDED`, `CHECKIN_CREATED`, `DM_RECEIVED`, `GROUP_MESSAGES`. **Group chat messages are collapsed:** one inbox row per recipient per conversation (for example "5 new messages in the family chat") that is updated in place with a count and the latest time. Opening the chat marks it read, and the next message starts a new row. A deleted target is skipped. Includes dedup and collapse tests. **API contract by Wed 09/12.** |
| W3-B2 | P1 | 1.0 | B1, W1-H3 | Android Inbox screen: list, unread badge on the navigation bar, mark read, open the target, deleted target handled. |
| W3-B3 | P1 | 1.0 | W2-B2 | Android WebSocket client (OkHttp): connect after login, reconnect with backoff, refetch over REST on a hint, refetch on resume. |
| W3-B4 | P1 | 0.5 | W2-B4, W2-B6 | Android: send a photo in chat (reuses the Photo Picker and upload from `W2-H4`). |
| W3-B5 | P0 | 0.5 | – | Idempotency audit: a table of every create endpoint and its natural key (`requestId`, `clientMessageId`, `commandId`, `sampleId`). Add a generic `Idempotency-Key` only where no natural key exists. A test per endpoint: same key twice gives one record. |
| W3-B6 | P1 | 1.0 | W2-T4, W1-B5 | Cursor sync API: `?since=<cursor>` for members, messages, moments, notifications, returning changes and tombstones so the app reconciles after being offline. **Contract by Wed 09/12.** |
| W3-B7 | P1 | 0.5 | – | `MIN_SUPPORTED_APP_VERSION`: a guard reads `X-Client-Platform` and `X-Client-Version` and returns `426 APP_UPDATE_REQUIRED` on business routes. `/health`, `/join`, `POST /v1/auth/refresh` and `POST /v1/auth/logout` are exempt. Value from an environment variable. Test. |
| W3-B8 | P0 | 0.5 | W2-B5 | Finish the Section 12.2 security suite: every checklist line maps to a test. Add `oasdiff breaking` to CI against the spec on `main`. |
| W3-B9 | P0 | 1.0 | – | Reserve for integration bugs. |

**Done when:** every P0 and P1 task of weeks 1–3 is merged, or it is on the cut list of Section 8 with the team's agreement. The demo script steps 1–10 of [14-demo-and-defense.md](14-demo-and-defense.md) run end to end on two devices against staging, even with rough edges.
**Checkpoint (Fri 11/12):** compare the done baseline days with the planned 29.75. Anything not merged by Sunday 13/12 is cut or moved to week 4 only if it is P0.

---

### Week 4 – Understand, test, fix, release (Mon 14/12 – Sun 20/12/2026)

**Goal:** every member understands the whole codebase well enough to defend it, T01–T15 have run on real devices, and `v1.0.0` is deployed and tagged. No new features. Monday and Tuesday are first used for any P0 task that is still open from week 3. **Code freeze on Fri 18/12** (after the tag). From then on only P0 fixes that the whole team agrees on.

**The walkthrough notes are report chapters.** Write them in report-ready form (purpose, Mermaid diagram, key decisions, tests, limits), so week 5 only edits and assembles them.

**Whole team**
- [ ] **Mon 14/12: bug bash**, 2 hours, at least 3 devices on staging, following the 10 demo steps. Every bug becomes an issue labelled P0, P1 or P2.
- [ ] **Tue 15/12 – Wed 16/12: walkthroughs**, 20 minutes per person plus questions. The audience asks at least 3 questions each. Answers that nobody can give become tasks in the author's fix list.
- [ ] **Wed 16/12:** release candidate `v1.0.0-rc1` is built (`W4-T2`).
- [ ] **Thu 17/12 – Fri 18/12:** final deploy, tag `v1.0.0`, install on the devices.

**Huy** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-H1 | P0 | 1.0 | – | Walkthrough of the Android app: navigation, DI, network and session, map and location flow, outbox and offline. Write `docs/modules/android.md` in report-ready form. |
| W4-H2 | P0 | 1.0 | – | **[human] Device test matrix:** 2–4 devices, at least 2 Android versions, Wi-Fi and mobile data. Log every bug as an issue. |
| W4-H3 | P0 | 0.5 | – | Cross-review: read Văn Bảo's chat and WebSocket code. Write 5 defense questions about it, with answers. |
| W4-H4 | P0 | 1.5 | – | Fix bugs from the bug bash and the device matrix. |
| W4-H5 | P0 | 0.5 | W4-T5 | **[human]** Install `v1.0.0` on 2 or more devices. Install the previous version over it once to prove an update keeps the data. Run demo steps 1–10 on it. |

**Ngọc Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-N1 | P0 | 1.0 | – | Walkthrough of auth, family, invite and revocation. Write `docs/modules/auth-family.md` in report-ready form. |
| W4-N2 | P0 | 1.5 | all endpoints | **Authorization review:** a table of every route against unauthenticated, outsider, member and owner. Add every missing test. Check the `/v1` prefix and the two public routes. Check that no endpoint trusts a client-sent user id. |
| W4-N3 | P0 | 0.5 | – | Cross-review: read Tuấn Anh's media storage and location code. Write 5 defense questions with answers. |
| W4-N4 | P0 | 1.0 | W4-T2 | Final deploy on the VPS from the release candidate: add the release SHA-256 fingerprint to `assetlinks.json`, apply migrations on a clean database, back up the database and media and restore once to prove the backup works, check that `/docs` is behind basic auth and matches the release spec. Done by Thu 17/12. |
| W4-N5 | P0 | 0.5 | – | Fix bugs. |

**Tuấn Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-T1 | P0 | 1.0 | – | Walkthrough of location and Moments, including freshness and F29. Write `docs/modules/location-moments.md` in report-ready form. |
| W4-T2 | P0 | 1.0 | freeze | **[human] Release APK** (Section 11): release keystore, `release` build type pointing to `https://<domain>/` with cleartext off, version code and name, the Maps key allows the release SHA-1, a `release.yml` workflow that builds and signs the APK on a `v*` tag and attaches it to a GitHub Release. Build `v1.0.0-rc1` by Wed 16/12. |
| W4-T3 | P0 | 0.5 | – | Cross-review: read Huy's outbox and offline code. Write 5 defense questions with answers. |
| W4-T4 | P0 | 1.5 | – | Fix bugs (location and Moments first). |
| W4-T5 | P0 | 0.5 | W4-N4 | Tag `v1.0.0` after the final deploy. The signed APK is attached to the GitHub Release. If the repository is private, share the APK by a link the instructor can open. |

**Văn Bảo** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W4-B1 | P0 | 1.0 | – | Walkthrough of chat, WebSocket, notifications and the test harness. Write `docs/modules/chat-realtime.md` in report-ready form. |
| W4-B2 | P0 | 2.0 | – | **[human] Run end-to-end flows A–E and tests T01–T15** on real devices against staging. Record the results in a table appended to [12-test-plan.md](12-test-plan.md). |
| W4-B3 | P0 | 0.5 | – | Cross-review: read Ngọc Anh's auth, invite and revocation code. Write 5 defense questions with answers. |
| W4-B4 | P0 | 0.5 | W4-N2 | Final run of the security suite and `oasdiff breaking` against the release spec. |
| W4-B5 | P0 | 0.5 | – | Triage bugs daily and fix them. |

**Done when:** all four walkthroughs happened and their notes are merged. T01–T15 results are recorded. `v1.0.0` is deployed, tagged and installs on two devices. No open P0 bug. Code freeze holds.

---

### Week 5 – Report, slides, video (Mon 21/12 – Wed 30/12/2026)

**Goal:** report, slides and demo video are finished and rehearsed. **Submission target: Wed 30/12, with Thu 31/12 as slack.** No code changes except P0 fixes agreed by the whole team and the work listed under "What changed on 24/12/2026" at the top. Stretch features F25–F27 are not scheduled (future work).

**Whole team**
- [ ] **Mon 21/12:** agree the outline of the report and the slides. Văn Bảo writes the video script from the 10 demo steps. Assemble the week 4 walkthrough notes as first drafts of the chapters.
- [ ] **Tue 22/12 – Wed 23/12:** drafts of all sections.
- [ ] **Thu 24/12:** slides finished, one full rehearsal with defense questions, two people who did not write a chapter read it.
- [ ] **Mon 28/12:** video recorded on the last release candidate and the production server, screenshots taken again for the report and slides.
- [ ] **Tue 29/12:** `v1.0.0` tagged, final read of the whole report.
- [ ] **Wed 30/12:** submit.

**Huy** (4.5 days)

| ID | Pri | Days | Task |
|---|---|---|---|
| W5-H1 | P0 | 1.5 | Report chapters: Android architecture, location and permissions, offline and outbox. Start from `docs/modules/android.md`. |
| W5-H2 | P0 | 1.5 | Record the demo video on two phones and screen capture, following the 10 steps of the script. |
| W5-H3 | P0 | 0.5 | Slides: Android part and demo. |
| W5-H4 | P0 | 0.5 | Fix P0 bugs only. |
| W5-H5 | P0 | 0.5 | Rehearsal and defense questions study. |

**Ngọc Anh** (4.5 days)

| ID | Pri | Days | Task |
|---|---|---|---|
| W5-N1 | P0 | 2.0 | Report chapters: backend architecture (Clean Architecture), security and authorization, deployment. Compile the whole report and fix the format. |
| W5-N2 | P0 | 0.5 | Slides: architecture and security. |
| W5-N3 | P0 | 0.5 | Sync the SRS with what was built: ERD and data dictionary against the final Prisma schema, export the final OpenAPI, mark features that were not built as future work in the Definition of Done (F15, F20, F23, F24, F25–F27, `audit_events`, avatar upload, refresh-token reuse detection). |
| W5-N4 | P0 | 0.5 | Update the README and write the demo run instructions, including "install unknown apps" for testers. |
| W5-N5 | P0 | 0.5 | Fix P0 bugs only. |
| W5-N6 | P0 | 0.5 | Rehearsal. |

**Tuấn Anh** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W5-T1 | P0 | 1.5 | W1-H5 notes | **OS-limits report** (required by the Definition of Done): background location limits, Doze, foreground service, what was observed on the team's devices (from the `W1-H5` notes), measured capture-to-receive-to-render timestamps (Section 12.3), what the app does not promise. |
| W5-T2 | P1 | 0.5 | W3-H7, W3-T9 | F29 and F28 evidence: the number of sends against the fixed 30-second interval and the latency numbers, with the test conditions. |
| W5-T3 | P0 | 1.0 | – | Report chapters: location, Moments, pervasive computing (freshness, context panel, F29 numbers, OS limits). Start from `docs/modules/location-moments.md`. |
| W5-T4 | P0 | 0.75 | – | Slides: problem, features, pervasive computing. |
| W5-T5 | P0 | 0.5 | – | Video: screen captures for the OS-limits and context parts, final edit. |
| W5-T6 | P0 | 0.25 | – | Rehearsal. |

**Văn Bảo** (4.5 days)

| ID | Pri | Days | Needs | Task |
|---|---|---|---|---|
| W5-B1 | P0 | 1.0 | W4-T5 | Second run of T01–T15 on `v1.0.0` and the production server. Update the results table. |
| W5-B2 | P0 | 1.0 | – | Report chapters: testing and results (T01–T15 table, security tests), chat and real-time, limits and future work. Start from `docs/modules/chat-realtime.md`. |
| W5-B3 | P0 | 1.0 | – | Video script, voice-over or subtitles. |
| W5-B4 | P0 | 0.5 | – | Slides: testing, results, limits and future work. |
| W5-B5 | P0 | 0.5 | W4-H3, W4-N3, W4-T3, W4-B3 | Collect all defense questions from the cross-reviews and update the Q&A in [14-demo-and-defense.md](14-demo-and-defense.md). |
| W5-B6 | P0 | 0.5 | – | Defense rehearsal: asks the Q&A questions to each member. |

**Done when:** the report, the slides and the video are submitted. Everyone can answer the defense questions about every module.

---

### Week 6 – Buffer (Mon 28/12 – Sun 03/01/2027)

Not planned. Use it only for a late report or for defense preparation if the defense date falls here. No new features. Keep the VPS and the domain until after the defense.

---

## 6. Planned load per person per week (baseline days)

| Week | Huy | Ngọc Anh | Tuấn Anh | Văn Bảo | Capacity |
|---|---|---|---|---|---|
| 1 | 6.5 | 7.0 | 7.0 | 6.5 | 7.5 |
| 2 | 7.5 | 7.0 | 7.5 | 7.5 | 7.5 |
| 3 | 7.5 | 7.5 | 7.25 | 7.5 | 7.5 |
| **Build total** | **21.5** | **21.5** | **21.75** | **21.5** | 22.5 |
| 4 | 4.5 | 4.5 | 4.5 | 4.5 | 4.5 |
| 5 | 4.5 | 4.5 | 4.5 | 4.5 | 4.5 |

Weeks 4 and 5 have no reserve rows, because the report date is fixed. The seed script for demo data and all stretch features are dropped to make room.

**Where the plan is tight**
- **Weeks 2 and 3 are planned at the limit for everyone.** The only reserve rows are `W3-H9` and `W3-B9`. Ngọc Anh and Tuấn Anh have none in week 3, so their overflow goes first to the weekend and then to the Monday and Tuesday of week 4.
- **Week 3 has the most open dependencies.** `W3-H4` needs the backend edge cases and cursor sync, `W3-T9` needs the outbox, and `W3-N8` needs reactions. Use fakes and merge in the order of the "Needs" column.
- **The factor of 1.67 is unproven.** If the team finishes less than 80% of the planned baseline days of a week, apply Section 8 on that Friday.
- **Huy is the review bottleneck.** Huy reviews all Android PRs, which increases in weeks 2 and 3 because the other three write Android too. See the rule in Section 2 for overflow.

## 7. Workload split (baseline days of the build weeks W1–W3)

| Member | Android | Backend | Other (tests, CI, deploy, PoC, review, reserve) | Total |
|---|---|---|---|---|
| Huy | 18.5 (54% of Android) | 0.5 (1% of backend) | 2.5 | 21.5 |
| Ngọc Anh | 5.5 (16%) | 13.5 (36%) | 2.5 | 21.5 |
| Tuấn Anh | 5.25 (15%) | 13.5 (36%) | 3.0 | 21.75 |
| Văn Bảo | 5.0 (15%) | 10.5 (28%) | 6.0 | 21.5 |
| **Team** | **34.25** | **38.0** | **14.0** | **86.25** |

Huy has no room for more backend work. If Huy finishes early, the first candidates to move to him are the Feed screen (`W2-T7`, 1.5 days) and the Check-in screen (`W3-T4`, 1.0 day).

## 8. Cut order if the team is behind

**Trigger.** At a Friday checkpoint, if the done share of the planned baseline days is below 80%, or a P0 task is more than 1 day late, cut the next unchecked step from this list and move the freed person onto the P0 task. **Checkpoints: Fri 27/11 (together with the GO/NO-GO), Fri 04/12, Fri 11/12.** In weeks 4 and 5 nothing new starts, so the same list is only used to drop unfinished work.

| Step | Cut | Saves (baseline days) | What still works | Notes |
|---|---|---|---|---|
| 1 | F25, F26, F27 and the other stretch items | 0 (not scheduled) | Everything | Recorded as future work. |
| 2 | F15, F20, F23, F24, `audit_events`, avatar upload, refresh-token reuse detection | 0 (not scheduled) | Everything | Recorded as future work in the Definition of Done. Avatar upload was built later, on 24 December 2026 (#414). |
| 3 | Invite link and Family name preview (`W3-N5`, `W3-N6`, `W3-N7`) | 2.0 | QR and typed code still join a Family after explicit confirmation | Update F03 to retain the Week 2 confirmation criteria. |
| 4 | F28 Context screen and F29 adaptive policy (`W3-T7`, `W3-T9`, `W3-H7`, `W5-T2`) | 1.75 | Fixed 30-second updates, no panel | Remove their lines from the Definition of Done. |
| 5 | F18 photo in chat (part of `W2-B4`, `W3-B4`) | about 1.0 | Location snapshot in chat (demo step 7) | Keep the location snapshot. |
| 6 | Cursor sync API (`W3-B6`) | 1.0 | Offline and reconcile by full refetch | `W3-H4` uses a full refetch. |
| 7 | F07 session (`W3-H5`, `W3-H7`) | 2.0 | Manual share with a duration (F06) | Keep the "may stop in background" wording. |
| 8 | F17 DM (`W2-B3`, DM part of `W2-B6`) | about 1.5 | Group chat | Update the Definition of Done. |
| 9 | WebSocket gateway and client (`W2-B2`, `W3-B3`) | 2.5 | Chat and map | Replace with refetch on resume and a 15-second poll while chat or map is open. Decide at Fri 27/11 from `W1-B3`. |
| 10 | F19 Inbox (`W2-B7`, `W3-B1`, `W3-B2`) | 3.0 | Comments and check-ins still work | The Definition of Done lists notifications, so edit it explicitly. |
| 11 | Hardening: rate limit, orphan cleanup (`W2-N7`, `W3-N4`) | 1.0 | Core security (membership checks, hashing, rotation) | Last, because the defense questions focus on security. |

**Never cut (P0):** Auth, Family and Invite, permissions onboarding, map, share and Stop, freshness, group chat, offline cache and outbox, privacy controls and revocation, the cross-family security tests, the OS-limits report, the walkthroughs of week 4.

## 9. Traceability

**Tests T01–T15** ([12-test-plan.md](12-test-plan.md))

| Test | Covered by |
|---|---|
| T01 | `W2-N1`, `W2-N2`, `W2-N3` |
| T02, T03, T12 | `W1-T10`, `W2-B5` |
| T04 | `W3-H4` |
| T05, T06 | `W3-H1`, `W3-H3` |
| T07 | `W3-T2`, `W3-T4`, `W3-T6` |
| T08 | `W2-T6`, `W2-T5`, `W3-N8` |
| T09 | `W3-T5` |
| T10 | `W2-N5` |
| T11 | `W3-H4`, `W3-T8` |
| T13 | `W1-B6`, `W3-B5` |
| T14, T15 | `W3-T8` |
| All, on real devices | `W4-B2`, `W5-B1` |

**Definition of Done** ([16-definition-of-done-and-references.md](16-definition-of-done-and-references.md))

| Item | Covered by |
|---|---|
| Signed release APK runs on at least 2 real devices | `W1-H5`, `W4-H2`, `W4-T2`, `W4-H5` |
| API runs on a rented VPS over HTTPS | `W1-N9`, `W2-N6`, `W4-N4` |
| Auth, Family, Invite, server-side authorization | `W1-N4`, `W1-N5`, `W1-N6`, `W2-N1`, `W4-N2` |
| Map, manual and session sharing, Stop, freshness | `W1-T6` to `W1-T9`, `W2-H1`, `W2-H2`, `W2-H3`, `W3-H5` |
| Saved places and check-in | `W3-T1` to `W3-T4` |
| Moments, photos, place, comments, reactions | `W2-T2` to `W2-T5`, `W2-H4`, `W2-T7`, `W3-H6`, `W3-N8` |
| Context screen and adaptive update policy, with a measured comparison | `W3-T7`, `W3-T9`, `W3-H7`, `W5-T2` |
| Group chat, DM, photo and location | `W1-B5`, `W2-B3`, `W2-B4`, `W2-B6`, `W3-T5`, `W3-B4` |
| Notifications and privacy controls | `W2-B7`, `W3-B1`, `W3-B2`, `W1-N7`, `W3-N1`, `W3-N2` |
| Room cache, drafts, outbox, offline demo | `W2-H5`, `W3-H1` to `W3-H4` |
| 8+ edge cases tested | `W3-T8`, `W4-B2`, `W5-B1` |
| Cross-family security tests | `W2-B5`, `W3-B8`, `W4-N2`, `W4-B4` |
| `/v1` and versioning policy, `oasdiff` check | `W1-N2`, `W3-B7`, `W3-B8` |
| SRS, ERD, API contracts, assignment table, demo video, OS-limits report | `W5-N3`, this file, `W5-H2`, `W5-T1` |
| Unbuilt F15/F20/F23/F24 recorded as future work | `W5-N3` |

## 10. Risks and fallbacks

| Risk | Fallback |
|---|---|
| The AI speed-up is smaller than 1.67 | Checkpoints on 27/11, 04/12 and 11/12 measure it. Apply Section 8 the same Friday. Do not add scope. |
| Nobody understands code that an agent wrote | The week 4 walkthroughs and cross-reviews. A member who cannot explain a module simplifies or rewrites it. This is also the main defense risk. |
| The agent invents a version, an API or a permission rule | Verify against the official docs or by building. Version numbers are checked in `W1-H1`. |
| Generated code has a security hole that its own tests miss | A second person reads the security-critical code. Break the rule once and see the test fail (Section 2). The authorization review in `W4-N2`. |
| Parallel agents collide on the same files | One branch per task, small PRs, one gatekeeper for `schema.prisma`, rebase before merge. |
| Huy is the bottleneck for Android PRs | Rule in Section 2: backend members who wrote Android review the overflow. `W3-H8` and `W3-H9` give Huy review time and reserve. |
| Maps or GPS does not work on the team's devices | Decide at the Fri 27/11 GO/NO-GO. Keep manual check-in and place tags. |
| Maps key leaks or billing quota is exceeded | Key restricted to package and SHA-1, kept in `local.properties`. Cache map tiles and requests. Prepare a fallback demo with the status list. |
| WebSocket does not run on Fastify ESM | Polling fallback (Section 8, step 9). Decided by `W1-B3`. |
| A contract is late | The Android author keeps working on the fake repository. A late contract is raised at the Wednesday check. |
| An API change breaks the app | Swagger first, tell the consumer, `oasdiff breaking` in CI from week 3. |
| The invite link does not open the app | Staging needs a stable HTTPS host so Android can verify the app link. The landing page button and the typed code still work. |
| The VPS is a single point of failure | Nightly database and media backup to a second place, a restore tested in `W4-N4`, and a demo fallback on a laptop with `docker compose up` on the local network. |
| The release keystore is lost | Keep it outside git, in a password manager shared by two members. Without it a new APK cannot update the installed one. |
| A release-only bug appears late (shrinking, cleartext, Maps key) | `assembleRelease` runs in CI from week 4 (`W1-T5`). Keep shrinking off unless the release smoke test passes. |
| The report is due 30/12, so a week 4 slip eats the report week | Write the walkthrough notes as report chapters. Apply Section 8 at the 11/12 checkpoint. Slides and video can be finished on Mon 28/12 and Tue 29/12; the report text cannot. |
| Estimates are off by 30% | The weekend, the Monday and Tuesday of week 4 and the cut order absorb it. Re-estimate at each Monday meeting. |

---

## 11. Deployment: VPS and release APK

One rented VPS serves staging (from week 2) and the final demo. The app is shipped as a signed release APK. It is not published on Google Play (Section 13: not ready for a public release with children's data).

### 11.1 Decisions before Wed 25/11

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
- Swagger (`/docs`) stays on for the contracts, but sits behind basic auth in Caddy.
- The debug build keeps cleartext HTTP for local development. The release build talks only to `https://<domain>/` and `wss://<domain>/` (Section 6.5).

### 11.3 Server checklist (`W1-N9`, `W2-N6`)

- [ ] Non-root deploy user, SSH by key only, root and password login off, `ufw` allowing 22, 80 and 443.
- [ ] Docker with the compose plugin, `restart: unless-stopped` on every service, log rotation on the Docker log driver.
- [ ] Secrets (JWT secret, database password, `MIN_SUPPORTED_APP_VERSION`) only in an env file on the server, mode 600, never in git or in the APK.
- [ ] Caddy proxies REST and WebSocket, and `/.well-known/assetlinks.json` and `/join` are reachable without auth.
- [ ] Nightly `pg_dump` and media copy to the backup place, with a restore tested once (`W4-N4`).
- [ ] An uptime check on `/health`.
- [ ] Smoke check after each deploy: `/health`, register, login.

### 11.4 Release APK checklist (`W4-T2`, `W4-N4`, `W4-T5`)

- [ ] Generate the release keystore once. Store it outside git, with a copy in a password manager shared by two members. Losing it means a new APK cannot update the installed one.
- [ ] `release` build type: `API_BASE_URL` is `https://<domain>/`, cleartext is off, `versionCode` and `versionName` are set, and the app sends `X-Client-Platform: android` and `X-Client-Version: <versionName>` (Section 6.7).
- [ ] The Google Maps key also allows the release SHA-1. Test the map on the release APK, because a wrongly restricted key shows a blank map.
- [ ] Add the release SHA-256 fingerprint to `assetlinks.json` and redeploy (`W4-N4`).
- [ ] `release.yml` builds and signs the APK on a `v*` tag, reading the keystore from encrypted GitHub secrets, and attaches the APK to a GitHub Release. If the repository is private, also share the APK by a link the instructor can open.
- [ ] Install the release APK on at least 2 devices and run demo steps 1 to 10. Install the previous version over it once to prove an update keeps the data.
- [ ] Testers must allow "install unknown apps" for the app that opens the APK. Put this in the demo run instructions (`W5-N4`).

### 11.5 Timeline

| When | What |
|---|---|
| Sat 21/11 – Sun 22/11 | `W0-B1`, `W0-N1`, `W0-N2`: CI, pre-commit hook and branch protection. |
| Mon 23/11 – Wed 25/11 | `W1-N9`: team decides who pays, the VPS size and the domain (Section 11.1). VPS and domain bought and hardened. |
| Wed 02/12 | `W2-N6`: deploy pipeline and smoke check done. Devices on different networks use this server from now on. |
| Week 3 | `W3-N6`: landing page and `assetlinks.json` with the debug fingerprint. |
| Wed 16/12 | `W4-T2`: release keystore, signed release candidate `v1.0.0-rc1`. |
| Thu 17/12 | `W4-N4`: final deploy, release fingerprint, backup restore test. |
| Fri 18/12 | `W4-T5`: tag `v1.0.0`, signed APK attached to the GitHub Release. Code freeze. |
| Mon 28/12 | Demo video is recorded on the last release candidate and the production server (first planned for 23/12). |
| Tue 29/12 | `v1.0.0` is tagged (first planned for 18/12). |
| After the defense | Final backup, then cancel the VPS and the domain. |
