# FamilyConnect

An Android app that keeps a family connected: voluntary location sharing, shared moments, and private chat in one place. Built for the *Mobile & Pervasive Computing* course by a team of four.

FamilyConnect is **not** a parental-control app. Everyone turns their own sharing on and off, nothing runs in secret, and the app works without location permission.

> **Status:** early scaffold. The requirements are written (see [docs](#documentation)); the code is a starting skeleton with a health endpoint and an app screen that calls it. No product feature is implemented yet.

## What it does

- Create a family and invite members with a time-limited QR/code.
- Show members' locations on a map while they share, always with freshness and accuracy, never as a guaranteed "live" position.
- Manual and session-based sharing that can be stopped at any time, saved places and manual check-in.
- Moments: photos with an optional place and time, comments and reactions.
- Family group chat and direct messages, including location snapshots.
- Offline cache, drafts and a retry outbox.

The full list of 29 features (F01–F29) and their priorities is in [docs/srs/02-feature-catalog.md](docs/srs/02-feature-catalog.md).

## Tech stack

| Part | Stack |
|---|---|
| Android app (`app/`) | Kotlin, Jetpack Compose, Material 3, Hilt, Retrofit + OkHttp + kotlinx.serialization, Navigation Compose. Planned: Room, WorkManager, Google Maps, Coil. |
| Backend (`api/`) | NestJS 12 on Fastify (native ESM), TypeScript 5, bun for packages, Node 22 at runtime. Planned: PostgreSQL + Prisma, JWT auth, WebSocket hints. Clean Architecture, enforced by `eslint-plugin-boundaries`. |
| Infra | Docker Compose (`api` + `postgres`); production on one VPS behind HTTPS. |

Details and rationale: [docs/srs/06-technical-architecture.md](docs/srs/06-technical-architecture.md).

## Repository layout

```
family-connect/
├─ app/                # Android project (Gradle, module :app)
├─ api/                # NestJS backend
├─ docs/
│  ├─ srs/             # Requirements and technical design, split by topic
│  └─ agents/          # Config for coding agents (issue tracker, labels, domain docs)
├─ docker-compose.yml
├─ AGENTS.md
└─ README.md
```

## Getting started

### Backend

Requires [bun](https://bun.sh) and Node 22.

```bash
cd api
bun install
bun run start:dev     # http://localhost:3000, Swagger UI at /docs
```

Other scripts: `bun run build`, `bun run lint` (includes the architecture boundary rules), `bun run test:e2e`, `bun run prisma:generate`, `bun run db:migrate` (requires `DATABASE_URL`).

The API is native ESM (`"type": "module"`), so relative imports in `api/src` and `api/test` must end in `.js`, for example `import { AppModule } from './app.module.js'`. Jest runs in ESM mode through `node --experimental-vm-modules`, which prints an experimental warning.

With Docker (API + PostgreSQL):

```bash
JWT_SECRET=$(openssl rand -base64 48) docker compose up --build
```

`JWT_SECRET` has no default: Compose refuses to start without it, and the API refuses a secret shorter than 32 bytes.

Health check: `GET http://localhost:3000/health` returns `{"status":"ok"}`.

### Android app

Requires Android Studio and a JDK 17+. Open the `app/` folder in Android Studio and let it sync. Android Studio creates `local.properties` with your SDK path.

The debug build reads the API URL from `BuildConfig.API_BASE_URL`:

| Where the app runs | API URL |
|---|---|
| Emulator | `http://10.0.2.2:3000/` (default) |
| Phone on a USB cable | run `adb reverse tcp:3000 tcp:3000`, then set `API_BASE_URL_DEBUG=http://localhost:3000/` |
| Phone on Wi-Fi | set `API_BASE_URL_DEBUG=http://<your-PC-LAN-IP>:3000/` in `app/local.properties`, and allow port 3000 through the firewall |

The debug build allows cleartext HTTP so it can talk to a local API; the release build is meant for HTTPS only. The home screen calls `/health` so you can confirm the app reaches the API.

> The Android project has not been built yet. Library versions in `app/gradle/libs.versions.toml` are unverified; if sync fails, check them first.

## Documentation

The requirements live in [`docs/srs/`](docs/srs/). Section numbers match the original SRS, so a reference such as "Section 6.6" points into the file that contains that section.

| File | Contents |
|---|---|
| [01-overview.md](docs/srs/01-overview.md) | Background, goals, principles, scope, architecture overview |
| [02-feature-catalog.md](docs/srs/02-feature-catalog.md) | The 29 features, priorities and owners |
| [03-actors-and-sharing-model.md](docs/srs/03-actors-and-sharing-model.md) | Actors, access matrix, location-sharing state machine |
| [04-specs-account-family.md](docs/srs/04-specs-account-family.md) | F01–F03: auth, family, invites |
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
| [10-work-plan.md](docs/srs/10-work-plan.md) | Section 10.2: week-by-week tasks per person (dates 21/11/2026 – 27/12/2026) with priority, estimate and dependencies, AI-agent rules, load per week, cut order, risks, VPS and release APK |
| [12-test-plan.md](docs/srs/12-test-plan.md) | E2E demos, security tests, non-functional goals |
| [13-risks-and-limits.md](docs/srs/13-risks-and-limits.md) | Risks and what is explicitly not promised |
| [14-demo-and-defense.md](docs/srs/14-demo-and-defense.md) | Demo script and defense Q&A (Sections 14 and 15) |
| [16-definition-of-done-and-references.md](docs/srs/16-definition-of-done-and-references.md) | Definition of done and references (Sections 16 and 17) |

## Contributing

Work is tracked in GitHub Issues. Agent-specific conventions (issue tracker, triage labels, domain docs) are in [AGENTS.md](AGENTS.md) and [`docs/agents/`](docs/agents/).
