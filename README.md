# FamilyConnect

An Android app that keeps a family connected: voluntary location sharing, shared moments, and private chat in one place. Built for the *Mobile & Pervasive Computing* course by a team of four.

FamilyConnect is **not** a parental-control app. Everyone turns their own sharing on and off, nothing runs in secret, and the app works without location permission.

> **Status:** Geofencing (F23) is not built. Release builds from this source include the opt-in background sharing proof of concept (F24), which still needs real device checks (#259). The [testing and results](docs/report/testing-and-results.md) and [limits and future work](docs/report/limits-and-future-work.md) describe the course release.

## What it does

- **Family:** create a family, invite members with a one-time QR code, code or link that expires, and manage members.
- **Location:** share with everyone or chosen members for a limited time, and stop at any time. The map always shows freshness and accuracy, never a guaranteed "live" position.
- **Context-aware updates:** while sharing, the app sends a location every 15 to 90 seconds depending on speed, battery and accuracy. The Context screen shows the current interval and the reason.
- **Places:** saved places, manual check-in, and a one-tap "Arrived" message.
- **Moments:** 1–10 photos with an optional place and time, comments, reactions and albums. EXIF and GPS data are removed from photos.
- **Messages:** group chat and direct messages with photos and location snapshots, help requests, quick status and an activity inbox.
- **Offline:** cached data, drafts, and an outbox that retries without creating duplicates.
- **Profile and language:** a profile picture that only the family can see, and the whole app in English or Vietnamese.
- **Privacy:** someone outside the family gets `404`, and a test suite checks every route that serves family data.

By default, live location updates are sent while the app is open. In builds with F24 enabled, users can choose **Keep sharing when I leave the app** to continue a session with a visible notification. The full feature list and priorities are in [docs/srs/02-feature-catalog.md](docs/srs/02-feature-catalog.md).

## Try the app

You need two phones with Android 8.0 or later to see sharing work.

1. Download `app-release.apk` from the [Releases](https://github.com/lengocanh2005it/family-connect/releases) page. It is signed and uses the production server.
2. Open the file on the phone. If Android blocks it, allow **Install unknown apps** for the browser or file manager you opened it with, then open the file again.
3. Register on both phones. The password needs at least 8 characters. The app follows the phone's language; the sign-in screen has a picker for English or Vietnamese.
4. On phone A, create a family and open **Invite to Family**. On phone B, choose **Join family** and scan the QR code.
5. On phone A, allow location access from the map's location button and start sharing. Phone B shows the marker within about 15 seconds.

The full 10-step demo is in [docs/demo/video-script.md](docs/demo/video-script.md).

## Tech stack

| Part | Stack |
|---|---|
| Android app (`app/`) | Kotlin, Jetpack Compose, Material 3, Hilt, Navigation Compose, Retrofit + OkHttp + kotlinx.serialization, Room, DataStore, WorkManager, Coil. Maps: MapLibre with OpenFreeMap (no API key); road routes from the public OSRM server. Location and QR scanning: Google Play services. |
| Backend (`api/`) | NestJS 12 on Fastify (native ESM), TypeScript 5, PostgreSQL 16 + Prisma 7, JWT auth with Argon2 password hashes, WebSocket hints. bun installs packages and runs scripts; Node 22 runs the server. Clean Architecture, enforced by `eslint-plugin-boundaries`. |
| Infra | Docker Compose on one VPS behind Caddy (HTTPS), with separate production and sandbox stacks and photos in private Azure Blob containers. GitHub Actions runs the checks, deploys the API from `main`, and builds the signed APK from a `v*` tag. |

Details and rationale: [docs/srs/06-technical-architecture.md](docs/srs/06-technical-architecture.md).

## Repository layout

```
family-connect/
├─ app/                # Android project (Gradle, module :app)
├─ api/                # NestJS backend, Prisma schema and migrations
├─ contracts/golden/   # Recorded API responses that the app's tests decode
├─ deploy/             # Production and sandbox stacks, backup and deploy scripts
├─ docs/               # Requirements, decisions, report, demo and test documents
├─ docker-compose.yml  # Local API + PostgreSQL
├─ AGENTS.md           # Rules for working with AI agents
├─ GLOSSARY.md         # Domain terms
└─ README.md
```

## Getting started

### Backend

Requires [bun](https://bun.sh), Node 22 and Docker (for PostgreSQL).

```bash
docker compose up -d db
cd api
bun install
cp .env.example .env
```

In `api/.env`, set `JWT_SECRET` to a long random value and point `DATABASE_URL` at the local database:

```
DATABASE_URL=postgresql://family:family@localhost:5432/familyconnect
```

Then create the tables and start the API. The scripts do not read `.env` by themselves, so pass it:

```bash
bun --env-file=.env run prisma migrate deploy
bun --env-file=.env run start:dev     # http://localhost:3000, Swagger UI at /docs
```

Health check: `GET http://localhost:3000/health` returns `{"status":"ok"}`.

To run the API in Docker instead of `start:dev`, apply the migrations as above, then run `docker compose up --build` from the repository root.

Checks: `bun run lint` (includes the architecture boundary rules), `bun run typecheck` and `bun run test`. The end-to-end and integration tests need a database and **empty every table in it**, so never point them at data you want to keep:

```bash
bun --env-file=.env run test:e2e
bun --env-file=.env run test:integration
```

The API is native ESM (`"type": "module"`), so relative imports in `api/src` and `api/test` must end in `.js`, for example `import { AppModule } from './app.module.js'`. Jest runs in ESM mode through `node --experimental-vm-modules`, which prints an experimental warning.

### Android app

Requires Android Studio and JDK 17. Open the `app/` folder in Android Studio and let it sync. Android Studio creates `local.properties` with your SDK path.

The debug build uses the emulator address by default. To change it, copy `app/.env.example` to `app/.env`, set `API_BASE_URL` and build again:

| Where the app runs | `API_BASE_URL` |
|---|---|
| Emulator | `http://10.0.2.2:3000/` (default) |
| Phone on a USB cable | `http://localhost:3000/`, after `adb reverse tcp:3000 tcp:3000` |
| Phone on Wi-Fi | `http://<your-PC-LAN-IP>:3000/`, with port 3000 allowed through the firewall |

The debug build allows cleartext HTTP so it can talk to a local API; the release build uses HTTPS only.

Checks, from `app/`:

```bash
./gradlew assembleDebug lint testDebugUnitTest
```

See [app/README.md](app/README.md) for how to add a screen. Deployment, backup and restore are in [deploy/README.md](deploy/README.md).

## Documentation

The requirements live in [`docs/srs/`](docs/srs/). Section numbers match the original SRS, so a reference such as "Section 6.6" points into the file that contains that section.

| File | Contents |
|---|---|
| [01-overview.md](docs/srs/01-overview.md) | Background, goals, principles, scope, architecture overview |
| [02-feature-catalog.md](docs/srs/02-feature-catalog.md) | The 30 features, priorities and owners |
| [03-actors-and-sharing-model.md](docs/srs/03-actors-and-sharing-model.md) | Actors, access matrix, location-sharing state machine |
| [04-specs-account-family.md](docs/srs/04-specs-account-family.md) | F01–F03, F30: auth, profile, family, invites, app language |
| [04-specs-location.md](docs/srs/04-specs-location.md) | F04–F10, F23–F29: permissions, map, sharing, check-in, freshness, extras, context |
| [04-specs-moments.md](docs/srs/04-specs-moments.md) | F11–F15: feed, posts, comments, albums |
| [04-specs-communication.md](docs/srs/04-specs-communication.md) | F16–F22: chat, notifications, SOS, offline, privacy |
| [05-e2e-flows.md](docs/srs/05-e2e-flows.md) | End-to-end flows A–E |
| [06-technical-architecture.md](docs/srs/06-technical-architecture.md) | Android and backend modules, permissions, freshness contract, tech stack, Clean Architecture |
| [06-api-versioning.md](docs/srs/06-api-versioning.md) | Section 6.7: `/v1` scheme, compatibility rules, minimum app version, deprecation, outbox and database rules |
| [07-database-design.md](docs/srs/07-database-design.md) | ERD, data dictionary, Room schema, API contracts, retention |
| [08-edge-cases.md](docs/srs/08-edge-cases.md) | Edge cases and how the product answers them |
| [09-pervasive-computing.md](docs/srs/09-pervasive-computing.md) | How the app demonstrates the course themes |
| [10-team-and-roadmap.md](docs/srs/10-team-and-roadmap.md) | Team split and the roadmap: 3-week build, 1-week finish, 1-week report (Sections 10 and 11) |
| [10-work-plan.md](docs/srs/10-work-plan.md) | Section 10.2: week-by-week tasks per person (dates 21/11/2026 – 30/12/2026) with priority, estimate and dependencies, AI-agent rules, load per week, cut order, risks, VPS and release APK |
| [12-test-plan.md](docs/srs/12-test-plan.md) | E2E demos, security tests, non-functional goals |
| [13-risks-and-limits.md](docs/srs/13-risks-and-limits.md) | Risks and what is explicitly not promised |
| [14-demo-and-defense.md](docs/srs/14-demo-and-defense.md) | Demo script and defense Q&A (Sections 14 and 15) |
| [16-definition-of-done-and-references.md](docs/srs/16-definition-of-done-and-references.md) | Definition of done and references (Sections 16 and 17) |

Other documents:

| Path | Contents |
|---|---|
| [docs/report/](docs/report/) | Testing and results, limits and future work, chat and realtime |
| [docs/demo/video-script.md](docs/demo/video-script.md) | The 10-step demo, shot by shot |
| [docs/defense/](docs/defense/) | Defense questions and the rehearsal plan |
| [docs/testing/](docs/testing/) | Device-run runbook, route authorization table, security checklist |
| [docs/modules/](docs/modules/) | Notes on each module |
| [docs/adr/](docs/adr/) | Architecture decisions |

## Contributing

Work is tracked in GitHub Issues. Agent-specific conventions (issue tracker, triage labels, domain docs) are in [AGENTS.md](AGENTS.md) and [`docs/agents/`](docs/agents/).
