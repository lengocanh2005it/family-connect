# Introduction

> Chapter for issue #66. Source: SRS Sections 1, 2, 3 and 10. Checked on 29 Dec 2026 against `v1.0.0-rc9` (`6ce32a69`).
> First draft made with an AI agent; Ngọc Anh reviews it.

## 1. Problem

Family members want to know that the others are well: where someone is when they choose to say so, that a child has arrived at school, what a relative did today. These needs are spread over a map app, a messaging app and a social network. The apps that do combine them are often built for monitoring: one person watches, and the others are watched.

FamilyConnect puts these functions in one Android app under a different rule: **everybody controls their own sharing**. It is not a parental-control product. It does not run in secret, cannot switch on another person's location, does not block other apps or uninstalling, and needs no root or Device Owner rights.

## 2. Goals

1. A private family space that people join by a one-time invite.
2. Location sharing that is off by default, limited in time, limited to chosen people, and can be stopped at any moment.
3. An honest picture of location: every position shows its age and its accuracy, and is never presented as "here now" when it is old.
4. Moments, chat and check-in that keep working without location permission and with a poor network.
5. Protection of family data on the server, so that a changed app cannot read another family.

These goals make the project a mobile and pervasive computing project, and not only a data-entry app. The app has to react to movement, battery, accuracy, permissions and network, and it has to say what it does not know.

## 3. Scope and result

The catalogue has 30 features (F01–F30). On 29 December 2026, 28 are in the release build.

| Area | Features | State |
|---|---|---|
| Account, family, invite, privacy | F01–F03, F22 | Built |
| Location, places, check-in, freshness | F04–F10 | Built |
| Moments, comments, albums | F11–F15 | Built |
| Chat, inbox, help message, offline | F16–F21 | Built |
| Context screen, adaptive updates | F28, F29 | Built; measured on synthetic journeys only |
| Battery level, "Arrived", quick status, app language | F25–F27, F30 | Built |
| Geofencing | F23 | Not built |
| Background sharing | F24 | Proof of concept in debug builds only |

"Built" means merged and covered by automated tests. The fifteen end-to-end scenarios were run on emulators, not on two real phones; the testing chapter gives the details.

## 4. Actors

| Actor | Can do |
|---|---|
| Family Owner | Invite and remove members, transfer ownership, dissolve the family |
| Family Member | See what is shared with them; share, post, chat and check in for themselves |
| Outsider | Nothing: the server answers as if the family did not exist |

The Owner role manages the group. It gives **no** extra right to see a location: an Owner sees a member only while that member shares with them.

## 5. System overview

```mermaid
flowchart LR
  A["Android app<br/>Kotlin, Compose, Room"] <-->|"HTTPS: REST"| C["Caddy<br/>TLS, reverse proxy"]
  A <-->|"WSS: hints"| C
  C <--> S["NestJS API<br/>7 modules"]
  S <--> D[("PostgreSQL 16")]
  S <--> B[("Private Azure Blob container<br/>photos")]
  G["Google Play services<br/>location, QR scanner"] --> A
  M["OpenFreeMap<br/>map tiles"] --> A
  A -->|"two positions, only when<br/>measuring a route"| O["Public OSRM server<br/>road routes"]
```

The app reads and writes through REST. The WebSocket only says that something changed; the app then fetches the data through REST, where access is checked. The map background comes from a public tile service that never receives a family member's position as data, although it can see which map area is requested. There is one exception to keeping positions inside our system: when a person taps "Measure distance from me", the app sends their own position and the member's position, without names, to the public OSRM server to get the road route. The limits chapter discusses this (L13).

## 6. Team and way of working

| Member | Main responsibility |
|---|---|
| Huy | Android core, map and sharing, offline, adaptive updates in the app |
| Ngọc Anh | Accounts, families, invites, privacy, database schema, deployment |
| Tuấn Anh | Location and Moments in the API, places and check-in, context screen, release build |
| Văn Bảo | Chat, real-time updates, notifications, test harness and security tests |

Most features were built in three weeks (23 November to 13 December 2026), then tested and fixed. The app language, profile pictures and battery level came after that. Each task is a GitHub issue with acceptance criteria and is merged through a pull request that must pass the automated checks.

The team used AI coding agents. The rules for them are in `AGENTS.md`: agents work from the specification and the API contract, never receive secrets or real personal data, and do not decide alone that a change is correct. Security-critical code must be read line by line by a second person, and every author must be able to explain their module. Where that second reading has not happened yet, the pull request says so.
