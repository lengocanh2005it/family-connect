# 06. Technical Architecture

## 6.1. Android modules

| Module | Technology | Responsibility |
|---|---|---|
| UI | Kotlin, Jetpack Compose, ViewModel, StateFlow | Auth, Home, Map, Feed, Chat and Settings screens |
| Location | FusedLocationProviderClient | Request a fix when permission is granted and the user acts on purpose |
| Maps | MapLibre with OpenFreeMap tiles (OpenStreetMap data, no API key) | Markers, accuracy, saved places, shared-location preview |
| Route to a member | Public OSRM server, called by the app (Retrofit) | Road route and length after a tap on "Measure distance from me"; a straight line when it does not answer. The request holds both people's coordinates (Section 13) |
| Media | Android Photo Picker, image loading library | Pick/display photos without scanning the whole gallery |
| Local | Room, DataStore | Bounded cache, outbox, drafts, UI settings |
| Background work | WorkManager | Retry suitable data; never used to promise continuous GPS streaming |
| Remote | Retrofit + OkHttp + kotlinx.serialization; OkHttp WebSocket | REST API, JWT (interceptor refreshes on 401), photo upload, real-time hints |
| Notifications | In-app inbox | Chat, comment, check-in, help and new-member events. Push (FCM) is not built |

## 6.2. Backend modules (NestJS + Fastify)

| Component | Job | Limits |
|---|---|---|
| Auth | Register/log in, short-lived JWT access token + refresh token, Argon2id password hashing (19 MiB, 2 iterations, 1 lane) | Login verifies against a fixed dummy hash if the email is unknown and returns the same `401` as a wrong password. Family access still requires a membership check. |
| PostgreSQL + Prisma | Families, invites, locations, posts, chats, notifications; migrations through Prisma | Foreign keys, unique constraints, transactions, timestamps |
| Authorization | Scope data by family, participant and recipient: `FamilyAccessPolicy` is called inside use cases; `JwtAuthGuard` in the presentation layer only authenticates identity (see 6.6) | No cross-family reads, even with a guessed ID; every sensitive endpoint has an "outsider calls it" test |
| REST endpoints | Join invite, revoke share, send message, membership changes (see 7.4) | Permission check + idempotency (`Idempotency-Key` / `clientMessageId` + unique constraint) |
| WebSocket gateway | Hints about message/location/post changes while connected | Best-effort; no delivery guarantee when the app is offline/killed; clients refetch over REST |
| Storage | Photos stored in private Azure Blob containers on the server, and on a local folder in development; served through an endpoint that checks access | No public URLs |
| Swagger | `@nestjs/swagger` generates OpenAPI as the API contract | Kotlin DTOs must match the OpenAPI document, reviewed on merge |

## 6.3. Android permission decisions

| Function | Permission or condition | In MVP? |
|---|---|---|
| View the map using shared locations | No GPS permission needed on the viewer's device | Yes |
| Get your own current location | `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` when the user acts | Yes |
| Pick photos | Android Photo Picker, preferably without asking for broad photo-read access | Yes |
| In-app inbox | No OS notification permission needed | Yes |
| Open an invite link | Verified Android App Link (`/.well-known/assetlinks.json`) plus a `familyconnect://join` fallback; no permission | Yes |
| Push notifications | `POST_NOTIFICATIONS` on Android 13+ | No (not built) |
| Background geofencing (F23) | Geofencing + may need `ACCESS_BACKGROUND_LOCATION` | No (not built) |
| Location Foreground Service (F24) | FGS type `location` + manifest/runtime constraints depending on API level | Opt-in proof of concept in debug and release builds |

**Not used:** Device Owner, Accessibility to monitor other apps, mandatory overlays, rooted devices, NFC, BLE or Wi-Fi Direct.

## 6.4. Freshness and accuracy contract

**The project's own rules (not an Android standard):**

- `FRESH`: a valid location sample was received at most 2 minutes ago.
- `STALE`: a valid location sample was received more than 2 minutes ago, but the sharing session is still active.
- `UNKNOWN`: no valid sample yet, or the data is implausible.
- `SHARING_OFF`: there is no valid sharing session, or it has been revoked/expired.
- `ACCURACY_LOW`: accuracy is worse than 100 m; it is shown alongside the freshness state and never overrides it.

Treat the client's `captured_at` as reference data only; `received_at` must use the server clock. A sample with an older `sample_sequence` or a duplicate `sampleId` must not overwrite a newer sample. `Live` should only be shown as "sharing, location updated X minutes ago", and never implies an uninterrupted GPS stream.

## 6.5. Chosen tech stack

**Android**
- Kotlin, Jetpack Compose + Material 3, Navigation Compose, ViewModel + StateFlow.
- Hilt (DI, KSP), Room, DataStore, WorkManager.
- Retrofit + OkHttp + `kotlinx.serialization`; OkHttp `WebSocket` for real-time hints.
- Coil (images), MapLibre (map), `play-services-code-scanner` (QR scanning, no camera permission needed), ZXing core (QR generation).
- minSdk 26. A single `:app` module with packages by feature (`auth/`, `family/`, `map/`, `moments/`, `chat/`, `core/`). Gradle version catalog (`libs.versions.toml`).
- Base URL per build type through `BuildConfig`. The debug build allows cleartext HTTP/WS through `network_security_config`; the release build is HTTPS/WSS only.

**Backend**
- NestJS 12 with the Fastify adapter, strict TypeScript 5. NestJS 12 is ESM-only, so the API runs as native ESM (`"type": "module"`, `module: nodenext`) and relative imports end in `.js`. TypeScript stays on 5.x until the toolchain (ts-jest, Nest CLI, decorators) is verified on TypeScript 7. Organized by Clean Architecture (Section 6.6).
- Dependency policy: a new dependency starts on the current stable major. Staying on an older major needs a written reason (for example, a toolchain that does not support the new one yet).
- Package manager: **bun** (`bun install`, `bun run`; the `bun.lock` lockfile is committed). The runtime is **Node 22** (the Dockerfile uses an `oven/bun` build stage and a `node:22-alpine` run stage), because Nest WebSocket/Prisma on the Bun runtime still carries risk.
- PostgreSQL + Prisma (schema + migrations). Section 7 documents the tables.
- Auth: short-lived JWT access token + refresh token, argon2.
- Real-time: `@nestjs/websockets` (`ws`), hints only.
- Tests: Jest in ESM mode (`ts-jest` ESM preset, run with `node --experimental-vm-modules`). Unit-test use cases with in-memory fake repositories; test repositories and run e2e tests against a real PostgreSQL. Includes the mandatory cross-family tests from Section 12.2.
- OpenAPI: `@nestjs/swagger`.
- Deploy: Docker Compose (`api` + `postgres`). Production runs on one rented VPS behind a Caddy reverse proxy with automatic HTTPS (see [10-work-plan.md](10-work-plan.md), Section 11). The app ships as a signed release APK. No Redis, queues or Kubernetes in the MVP.

**Repository (monorepo)**
```
family-connect/
├─ app/                # Android (Gradle project, module :app)
├─ api/                # NestJS backend, prisma/, test/
├─ docs/               # SRS (docs/srs/) and agent docs (docs/agents/)
├─ docker-compose.yml
├─ README.md
├─ AGENTS.md
└─ .github/workflows/  # app and API checks, API image and deploy, release APK, uptime check
```
No pnpm/Turborepo/Nx: there is only one JS package. The contract between Kotlin and NestJS is OpenAPI plus Section 7.4.

**Developing on a device:** an emulator calls `http://10.0.2.2:3000`; a physical phone on a cable uses `adb reverse tcp:3000 tcp:3000`; a physical phone on Wi-Fi uses the PC's LAN IP (the backend binds `0.0.0.0` and port 3000 is open in the firewall). For a multi-phone demo on different networks, deploy early or use an HTTPS tunnel.

## 6.6. Backend: Clean Architecture

**Dependency rule:** dependencies point inward only. `presentation → application → domain`. `infrastructure` depends on `application`/`domain` through ports (interfaces); there is no dependency in the opposite direction.

| Layer | Contains | May import | Must not import |
|---|---|---|---|
| `domain` | Entities, value objects, pure business rules (for example `ShareSession.isActive(now)`, `LocationFreshness`), domain errors | Plain TypeScript | NestJS, Prisma, Fastify |
| `application` | Use cases (one class per action: `ClaimInviteUseCase`, `PublishLocationUseCase`, `SendMessageUseCase`), ports (`FamilyRepository`, `ShareRepository`, `MediaStoragePort`, `Clock`, `IdGenerator`, `TransactionRunner`), `FamilyAccessPolicy`, commands/results | `domain` | Prisma, Fastify. NestJS only for `@Injectable()` / `@Inject()` |
| `infrastructure` | Prisma repositories (implement ports), Prisma model ↔ entity mappers, media storage (Azure Blob or local folder), argon2 hasher, JWT signer | `application`, `domain` | `presentation` |
| `presentation` | Controllers, WebSocket gateways, request/response DTOs (class-validator + Swagger), `JwtAuthGuard`, an exception filter that maps domain errors to HTTP status | `application` | `infrastructure` |

**Folder structure**
```
api/src/
├─ modules/
│  ├─ auth/           # each module has:
│  ├─ family/         #   domain/  application/
│  ├─ location/       #   infrastructure/  presentation/
│  ├─ moments/        #   <name>.module.ts (composition root)
│  ├─ chat/
│  ├─ notifications/
│  └─ realtime/       #   WebSocket gateway and hints
├─ shared/            # Clock, IdGenerator, base DomainError, pagination
├─ app.module.ts
└─ main.ts            # Fastify bootstrap, Swagger, ValidationPipe
```

**Conventions**
- Controllers and gateways only parse input, call exactly one use case and map the result. They contain no business logic and never call Prisma.
- Authorization and invariants (membership, share expired/revoked, freshness, idempotency) live in use cases/domain, so REST and WebSocket share one checking path. `JwtAuthGuard` only authenticates identity and passes `userId` into the use case; use cases never read the request object.
- Each feature's Nest module is where ports are wired to implementations: `{ provide: ShareRepository, useClass: PrismaShareRepository }`.
- The Prisma Client and models exist only inside `infrastructure`. Domain entities are separate classes, converted through mappers.
- Use cases that need atomicity (`createFamily`, `claimInvite`) run through the `TransactionRunner` port, implemented with Prisma `$transaction`.
- Time comes from the `Clock` port (server clock), so freshness/expiry rules are testable.
- Domain errors (`NotFamilyMember`, `ShareExpired`, `InviteAlreadyUsed`, ...) are mapped by an exception filter to 403/404/409/410. A resource outside the family returns 404 so that its existence is not revealed.
- No CQRS, event bus or mediator in the MVP. Simple read queries (feed, lists) still go through a repository port; controllers never call Prisma.
- Thin CRUD modules (profile, notification list) keep the four layers, but a use case may simply call the repository directly; no extra abstraction is added.

**Enforcement**
- CI runs `eslint-plugin-boundaries` to block imports that point the wrong way.
- Domain and use cases: unit tests with in-memory fakes, no database needed.
- Prisma repositories: tested against a real PostgreSQL. Every sensitive endpoint has a cross-family e2e test (Section 12.2).

## 6.7. API versioning and backward compatibility

Business endpoints live under `/v1`, and changes inside a version must stay backward compatible with older app builds. The full policy (scheme, compatibility rules, minimum app version, deprecation, outbox and database rules) is in [06-api-versioning.md](06-api-versioning.md).
