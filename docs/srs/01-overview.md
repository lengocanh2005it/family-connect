# 01. Overview, Goals and Scope

> **SRS / Technical Scope proposal v1.0 · 2026-11-04**
> **Course:** Mobile & Pervasive Computing · **Team:** 4 members
> **Platform:** Android (Kotlin, Jetpack Compose, Room), NestJS (Fastify) + PostgreSQL + Prisma backend, MapLibre + OpenFreeMap maps, Fused Location Provider
> **Goal:** A product that can be demoed on 2–4 phones, with realistic business flows and clearly handled exceptions.

**Document status:** This began as a proposal. The system is now built: the state of each feature is in [Section 2](02-feature-catalog.md), and what was tested is in [Section 12.4](12-test-plan.md). GPS thresholds are the project's own choices, not Android guarantees.

## 1.1. Background and problem

Family members want to stay in touch, see each other's **voluntarily shared** location, announce that they have arrived somewhere, post moments tagged with a place, and talk directly in a private space. Today these functions are scattered across maps, messaging apps and social networks.

**FamilyConnect** combines these capabilities in one Android app. It is **not a Parental Control product**: it does not lock other apps, does not monitor secretly, does not prevent uninstalling, and does not need Device Owner, Accessibility Service or root.

## 1.2. Product goals

1. Create a family group with an invite/join mechanism and basic permissions.
2. Show members' locations while they are sharing, with reasonable **freshness** and accuracy.
3. Support manual and session-based location sharing that can be stopped at any time, plus check-in and frequently visited places.
4. Create moment posts with a photo, text, time and an **optional attached location**, with comments and reactions.
5. Family group chat and direct chat; send a location in a message **through an explicit user action**.
6. Keep working under partial connectivity: read from cache, save drafts, re-sync supported actions.
7. Demonstrate **Mobile & Pervasive** computing through GPS, location-time context, network state, notifications and multi-device interaction.

## 1.3. Key principles

- **Consent-first:** each person turns their own sharing on and off; other members cannot enable GPS remotely.
- **No sharing by default:** real-time location and locations attached to posts or messages require an explicit user action.
- **Never assume a location is current:** every location carries `captured_at`, `received_at`, `accuracy_m`, `sharing_state` and a freshness state.
- **No guessing motives:** a missing signal does not prove that a member deliberately turned off the network or GPS, or uninstalled the app.
- **Degrade gracefully without permissions:** chat, moments and family features keep working without Location Permission.
- **No background location for the MVP:** location is only read while a sharing screen or mode is actively running; foreground location is always preferred.
- **No absolute real-time promise:** real-time is best-effort updates, not uninterrupted continuous tracking.
- **Authorization lives on the server:** NestJS verifies the JWT (guard) and membership (use case) on every endpoint; the client is never trusted to declare who may see a location.
- **Privacy and children's data:** the team only demos with consenting accounts; a real release aimed at children would need guardian consent and legal/Google Play review.

## 1.4. Scope and priority

- **P0 — Foundation:** required for the end-to-end flows to work.
- **P1 — Core:** the main value of the product.
- **P2 — Extension:** can be done after P0/P1 are stable; not a mandatory completion criterion.

**MVP target:** F01–F14, F16–F19, F21–F22 and F28–F29 (22 features; F15 albums moved to P2). **F20 — SOS** is P2 to avoid being mistaken for a rescue service. **F23–F24** are optional background-GPS / geofencing extensions. **F25–F27** (battery level, "Arrived" button, quick status) are small P2 extras that reuse existing endpoints. Although the feature count is high, depth of the vertical flows takes priority over the number of screens.

## 1.5. Architecture overview

```mermaid
flowchart LR
    A["Android A · Kotlin / Compose / Room"] <-->|"Auth, families, locations, moments, chat"| S["NestJS API (Fastify) · JWT Auth / REST / WebSocket / Storage · PostgreSQL (Prisma)"]
    B["Android B · Kotlin / Compose / Room"] <-->|"Data sync and updates"| S
    G["Google Play services · Location"] -->|"Location when permission is granted"| A
    G -->|"Location when permission is granted"| B
    M["OpenFreeMap · map tiles"] --> A
    M --> B
    A -->|"Two positions, only when measuring a route"| R["Public OSRM server · road routes"]
    B --> R
```

**A single APK** serves every member. The group roles `OWNER`/`MEMBER` exist for group management and **do not grant any secret-monitoring power**.
