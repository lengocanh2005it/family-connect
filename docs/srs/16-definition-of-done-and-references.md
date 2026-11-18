# 16. Definition of Done

- [ ] A signed release APK runs on at least 2 real Android devices, and the API runs on a rented VPS over HTTPS.
- [ ] Auth + Family + Invite + server-side authorization (use case + policy) exist.
- [ ] Map + manual/session location sharing + Stop + freshness exist.
- [ ] Saved Places + Manual Check-in exist.
- [ ] Moments + photos + optional place + comments/reactions exist.
- [ ] Group Chat + DM + photo/location snapshot exist.
- [ ] In-app notifications and privacy controls exist.
- [ ] Room cache/drafts/outbox exist, with one offline/reconnect demo.
- [ ] The Context screen (F28) and the adaptive update policy (F29) exist, with a measured comparison against a fixed 30-second interval.
- [ ] 8+ edge cases have been tested for real, including permission denied, app restart, stale, revoke and duplicate retry.
- [ ] Basic security tests against cross-family reads/writes exist.
- [ ] Endpoints are served under `/v1`, and the API versioning policy (Section 6.7) is applied, including the OpenAPI breaking-change check.
- [ ] The SRS, ERD, API contracts, assignment table, demo video and an OS-limits report exist.
- [ ] If F15/F20/F23/F24 have no proof of concept, they are recorded as *future work* and never claimed as done. The same applies to F25–F27 if they are not built and tested.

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
