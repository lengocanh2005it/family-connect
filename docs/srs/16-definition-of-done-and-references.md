# 16. Definition of Done

State on 29 December 2026 (`v1.0.0-rc9`). A box is ticked only when the evidence is recorded in the repository or on GitHub.

- [ ] A signed release APK runs on at least 2 real Android devices, and the API runs on a rented VPS over HTTPS. *The API part is done; the APK on two devices is open (#62).*
- [x] Auth + Family + Invite + server-side authorization (use case + policy) exist.
- [x] Map + manual/session location sharing + Stop + freshness exist.
- [x] Saved Places + Manual Check-in exist.
- [x] Moments + photos + optional place + comments/reactions exist.
- [x] Group Chat + DM + photo/location snapshot exist.
- [x] In-app notifications and privacy controls exist.
- [ ] Room cache/drafts/outbox exist, with one offline/reconnect demo. *Built; the demo on real devices is open (#61).*
- [ ] The Context screen (F28) and the adaptive update policy (F29) exist, with a measured comparison against a fixed 30-second interval. *Built and compared on synthetic journeys; the measurement on real devices is open (#102).*
- [ ] 8+ edge cases have been tested for real, including permission denied, app restart, stale, revoke and duplicate retry. *Run on emulators (Sections 12.4.2 and 12.4.3); the real-device run is open (#61).*
- [x] Basic security tests against cross-family reads/writes exist.
- [x] Endpoints are served under `/v1`, and the API versioning policy (Section 6.7) is applied, including the OpenAPI breaking-change check.
- [ ] The SRS, ERD, API contracts, assignment table, demo video and an OS-limits report exist. *The demo video is open (#68). The [OS-limits report](../report/os-limits.md) exists, without measurements on real phones.*
- [x] Features without a proof of concept are recorded as *future work* and never claimed as done (Section 16.1).

## 16.1. Future work: not built

| Item | State |
|---|---|
| F23 geofencing | Not built. Manual check-in (F09) covers the need. |
| F24 background sharing | Opt-in proof of concept in debug and release builds from current source. Testing on real devices is still pending (#259). |
| `audit_events` | Not built. No table and no log of sensitive actions beyond the request records in Section 7.2. |
| Refresh-token reuse detection | Not built. A used refresh token is refused, but using it again does not end the session. |
| Push notifications (FCM) | Not built. The app fetches again when it is opened. |

F15, F20, F25, F26 and F27 were planned as extensions and are built. Their open parts are in [limits and future work](../report/limits-and-future-work.md).

---

# 17. Technical References

1. Android Developers — [Access location in the background](https://developer.android.com/develop/sensors-and-location/location/background): principle of requesting minimal permissions, background location limits.
2. Android Developers — [Request location permissions](https://developer.android.com/develop/sensors-and-location/location/permissions): Approximate vs Precise and runtime permissions.
3. Android Developers — [Background Location Limits](https://developer.android.com/about/versions/oreo/background-location-limits): restrictions on updates in the background.
4. Android Developers — [Restrictions on starting foreground services from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start): foreground service limits depending on the Android version.
5. Google Play Console Help — [Understanding location in the background permissions](https://support.google.com/googleplay/android-developer/answer/9799150): release policy for background location.
6. Android Developers — [Guide to app architecture](https://developer.android.com/topic/architecture): UI / data / domain, local-first principles.
7. NestJS Docs — [Guards](https://docs.nestjs.com/guards): JWT authentication in the presentation layer.
8. NestJS Docs — [Gateways](https://docs.nestjs.com/websockets/gateways): WebSocket hints, not a replacement for an authoritative fetch.
9. Prisma Docs — [Prisma Migrate](https://www.prisma.io/docs/orm/prisma-migrate): schema migrations.
10. Android Developers — [Network security configuration](https://developer.android.com/privacy-and-security/security-config): allowing cleartext HTTP/WS in the debug build.

**Closing note:** FamilyConnect is a proposal that grew out of the keywords provided by the instructor: *location sharing, time-based positioning, moment sharing, messaging, checking relatives' locations, GPS-related features, attaching a place to a moment, and comments*. Extensions such as saved places, offline support, check-in, privacy and the NestJS backend architecture are the team's own proposed design and are not requirements the instructor has confirmed.
