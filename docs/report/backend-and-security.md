# Backend, Security and Deployment

> Chapter for issue #66. Owner: Ngọc Anh (W5-N1). Sources: SRS Sections 6 and 7, `docs/modules/auth-family.md`, the ADRs and `deploy/`.
> First draft made with an AI agent on 24 Dec 2026 against `main` (`cd11f131`). Ngọc Anh checks it before submission.

## 1. Architecture

The API is one NestJS application on Fastify, written in TypeScript, with seven modules: auth, family, location, moments, chat, notifications and realtime. It offers 64 operations under `/v1` and stores its data in 26 PostgreSQL tables.

Each module follows Clean Architecture. Dependencies point inwards only.

```mermaid
flowchart LR
  P["presentation<br/>controllers, gateway, DTOs"] --> A["application<br/>use cases, ports, access policy"]
  A --> D["domain<br/>rules without framework"]
  I["infrastructure<br/>Prisma, Blob storage, Argon2, JWT"] -->|"implements ports"| A
  I --> D
```

| Layer | Example | Must not know |
|---|---|---|
| Domain | "A share is active until it expires or is revoked" | NestJS, Prisma, HTTP |
| Application | `ClaimInviteUseCase`, `FamilyAccessPolicy` | Prisma, HTTP |
| Infrastructure | `PrismaAuthRepository` | Controllers |
| Presentation | `FamilyController` | Prisma |

The rule is not only written down: `eslint-plugin-boundaries` fails the build when an import points the wrong way. The benefit is practical. A use case can be tested with in-memory repositories and a fixed clock, so rules such as "expired after 15 minutes" need no database and no waiting.

One module uses another only through its application ports. For example, removing a member must also stop that member's shares and close their conversations. The family module calls a revocation port, and the work runs in the caller's transaction, so nothing is revoked halfway.

## 2. Data model

Three ideas shape the schema; the full ERD is in SRS Section 7.

- **Membership is a row with a status.** Leaving a family makes the row inactive. A partial unique index allows one active family per person (ADR 0007).
- **The database guards the invariants.** Unique constraints, not only code, prevent a second membership, a second reaction or a duplicate message, also when two requests race.
- **Migrations only move forward.** A merged migration is never edited, and one person guards the schema file.

## 3. Repeated requests

A phone that loses the answer to a request sends it again. Every creating request therefore carries a key made by the client: `requestId`, `commandId` or `clientMessageId`. The first request creates the row. A repeat returns the same result. The same key with other content gets `409`, because that is an error in the client and must be visible.

An invite is stricter, because it works once. The claim runs in one transaction with a fixed lock order. If two people claim together, one joins and the other gets `409`; if the same person repeats the request, they get the same family (ADR 0006).

## 4. Security

### 4.1 Accounts and sessions

| Element | Choice |
|---|---|
| Password | Argon2id (19 MiB, 2 iterations). Sign-in takes the same path for an unknown email, so it does not reveal which emails exist |
| Access token | JWT, 15 minutes, one fixed algorithm |
| Refresh token | 256 random bits, 30 days, stored only as a hash, replaced on each use |
| Every request | Checks that the session is still open, not only that the signature is valid |

The last row costs a database read per request. In return, signing out works at once: a token that has not yet expired stops working, for REST and for the WebSocket (ADR 0004).

### 4.2 Access to family data

The guard answers "who is this?". The use case answers "may they see this?". The second question is asked in **every** use case that touches family data, in one way: the membership condition is part of the database query. An outsider and a wrong identifier produce the same empty result and the same `404`, so the answer does not confirm that a family exists.

| Attack | Answer |
|---|---|
| Guess another family's id | `404`, same body as for a random id |
| Name another person as sender or owner | The field does not exist; the person comes from the token |
| Keep using the app after being removed | Membership is read on each request, so the next one fails |
| Keep a WebSocket open after being removed | Access is checked again before each hint |
| Guess an invite code | 80 random bits, valid 15 minutes by default, stored as a hash, attempts limited |
| Read a photo by its address | There is no public address; the API checks access and then streams the file |

Photos are decoded and encoded again on upload, which removes EXIF and GPS data. Input is limited to JPEG, PNG and WebP and to 10 MB. A profile picture is also cut to a 512 px square; only its owner and people in the same family can load it.

Sign-in, registration and the invite operations are rate limited per address and, where it helps, per account. For example, sign-in allows 20 attempts per address in five minutes and 10 per email in fifteen.

### 4.3 How we know that it works

A test walks over **every** route of the application and calls it as an outsider and as a former member. A new route without an entry in that list fails CI. For the most important rules we also removed the check on purpose and confirmed that tests turned red. The testing chapter gives the numbers.

### 4.4 What is missing

- A stolen refresh token that was already used is refused, but the session is not ended.
- Refreshing a token and sending chat messages have no rate limit.
- There is no audit log of sensitive actions.
- The rule for profile pictures (#415) was tested, also by breaking it, but had not been read by a second person on 24 December. <!-- PENDING: second reader of the #415 access rule, before v1.0.0 -->

## 5. Privacy by design

| Principle | In the system |
|---|---|
| Consent | Sharing is off by default and is started by the person, for a limited time and chosen people |
| Control | One action stops all sharing on all devices (ADR 0008) |
| Transparency | Settings lists who can see the person now |
| Data minimisation | Position samples are deleted after 24 hours (ADR 0009); no travel history is offered |
| Deletion | A person can request deletion of their data; it is then handled by hand |

## 6. API contract

The OpenAPI document is generated from the code. On each pull request, CI compares it with the main branch and stops a breaking change. The API's end-to-end tests also record real answers, and the app's unit tests decode those same files, so the two sides cannot drift apart unnoticed. Published apps keep working within `/v1`; if a version must be retired, the server can refuse apps below a minimum version with `426`. Signing out and stopping a location share still work for them.

## 7. Deployment

```mermaid
flowchart LR
  PR["Pull request"] --> CI["Checks:<br/>lint, types, tests, contract"]
  CI --> M["main"]
  M --> IMG["API and migration images"]
  IMG --> P["Production:<br/>migrate, restart, smoke test"]
  P --> SB["Sandbox:<br/>same steps"]
  T["Tag v*"] --> APK["Signed APK on GitHub Releases"]
```

Production and sandbox run on one Azure virtual machine (2 vCPU, 4 GB) with Docker Compose. Each has its own database, photo container, secrets and network. Caddy provides HTTPS and is the only public entry; the API documentation needs a password. The machine reads the photo storage with its own identity, so no storage key is kept in a file.

A merge into `main` builds the images, applies the migrations, restarts the API and checks its health. The signed APK is built by CI from a version tag, and the signing key exists only as a CI secret. A scheduled job calls the health address.

Databases and photos are backed up every night. On 23 December 2026 a production dump was restored into an empty database: 27 tables and all migrations matched. Restoring photos was not tried, and no automatic copy leaves the machine, so losing the machine would also lose the backups. <!-- PENDING: copy one backup off the VM before the submission (Ngọc Anh, #62) -->

## 8. Design decisions

| Decision | Alternative | Reason |
|---|---|---|
| One application with modules | Microservices | One team and one database; transactions across modules are needed |
| `404` for outsiders | `403` | Does not reveal that something exists |
| Session check on every request | Trust the token until it expires | Sign-out must work at once |
| One virtual machine | Kubernetes, managed services | Enough for a class demo; cheap and easy to explain |
| In-process timers for cleanup | Queue service | Little work; one instance |

The price of the last two decisions is that the API runs as a single instance. The limits chapter describes what would have to change.
