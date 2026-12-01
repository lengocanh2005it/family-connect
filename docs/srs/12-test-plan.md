# 12. Test Plan and Acceptance Criteria

## 12.1. Mandatory end-to-end demos

| ID | Scenario | Expected result |
|---|---|---|
| T01 | Owner A creates a family, B joins through the QR | B enters the right family; an expired/replayed token creates no duplicate membership |
| T02 | A shares a location while the app is in the foreground, B opens the map | B sees only the permitted location, with timestamp/accuracy |
| T03 | A taps Stop Sharing | After a refresh B can no longer view the active location; the server rejects access after the revoke |
| T04 | A revokes Location Permission | No GPS is collected; Chat/Moments still work |
| T05 | A loses the network for 5 minutes | B does not show the marker as live; A can read the cache/drafts |
| T06 | A restores the network | Valid outbox items are retried, with no duplicate messages |
| T07 | A checks in manually | The timeline shows `MANUAL` and the appropriate verified/unverified state |
| T08 | A posts a photo + place tag, B comments | B reads the right post and the right comment; a user from another family is blocked |
| T09 | A sends coordinates in the chat | B opens the snapshot on the map; no automatic continuous tracking |
| T10 | B is removed from the family | B has no API access after the revoke; reconnecting clears the relevant cached state |
| T11 | B logs in on another device | A previously stopped/expired share session is not turned on again |
| T12 | A client calls the API with a guessed different `family_id` | The API rejects the read/write (403/404) |
| T13 | Send the same `client_message_id` twice | Exactly one message on the server |
| T14 | Obtain a fix with very low accuracy | The UI shows it as approximate and does not conclude that the user arrived |
| T15 | App A is force-stopped / uninstalled during a share | No signal is promised; the session expires server-side, and B has clear freshness data |

## 12.2. Security tests

- Auth use-case unit tests use in-memory fakes and a controlled clock. HTTP and Swagger checks use the mounted Auth controllers.
- On real PostgreSQL, concurrent refreshes with the same token produce one `200` and one `401`. The replacement remains usable after the rejected retry.
- Logout with a rotated token ends its session, invalidates any credentials issued by a racing refresh, and is safe to retry. New protected HTTP requests and WebSocket handshakes reject those credentials while a separate Auth Session works.
- With `MIN_SUPPORTED_APP_VERSION` enabled, register and login enforce it. Refresh and logout still accept requests from an older build.
- With two Profiles signed in on real PostgreSQL, each session reads its own Profile in `GET /v1/me`. `PATCH /v1/me` changes only the caller's display name even if the body includes the other Profile's ID, and preserves both emails. Missing or invalid names return `400`. Missing or revoked credentials return `401` for both routes. Swagger generated from the mounted controller matches the Profile contract.

- A Member of group A cannot query group B's moments, location_samples or messages.
- A Member cannot forge the `sender_id` or the `owner_user_id` of a location share.
- A person who was not invited cannot claim a QR that was already used or has expired.
- A revoked member cannot read new locations through the endpoint, even while still holding the old `share_id`.
- Private media storage: photos cannot be accessed through a public URL that is not authorized.
- Retrying with the same `client_message_id`, `client_sample_id` or `requestId` creates no duplicate record.
- W1-N6 on real PostgreSQL: two concurrent creates with the same Profile and request ID produce `201` and `200` for one Family with one active OWNER membership. Different Profiles can use the same key independently. Changed names on an accessible retry return `409`. Retrying after dissolution or loss of membership returns `404` and creates no Family or membership.
- W1-N6 reads include only active memberships. The member list returns identical `404` responses for absent Families and outsiders. With the same access JWT, a caller sees `200` before their membership is deactivated and `404` afterwards. Swagger generated from the mounted controllers matches the three route contracts.
- Backward compatibility: `oasdiff breaking` against the previous release spec reports no breaking change on `/v1`; golden requests from the previous release are still accepted, and golden responses still decode in the Kotlin DTOs (Section 6.7).
- An app build below `MIN_SUPPORTED_APP_VERSION` receives `426` with `APP_UPDATE_REQUIRED`, and cached data stays readable.

## 12.3. Non-functional goals (defined so they can be measured; not yet proven)

- Demo on **at least 2 real Android devices**; check 1 device with a different Android version if available.
- Test on Wi-Fi and on a mobile network if conditions allow.
- Every P0/P1 flow has a video/log/screenshot test case.
- Network state, location permission, pending queue and errors are shown transparently.
- Do not guess a "1-second real-time" latency before benchmarking; measure capture/receive/render timestamps and report them.
- F29 send policies are first compared by replay (Section F29 replay experiment in `04-specs-location.md`): `./gradlew :app:testDebugUnitTest --tests '*ReplayExperimentTest*'` from `app/` writes `app/app/build/reports/f29/replay.md`. Replay results are synthetic and are reported separately from real-device results (#102); neither alone proves a battery saving.
- F29 replay compares send policies over a fixed observation stream; adaptive acquisition in replay only samples that stream more sparsely. Closed-loop acquisition (requested versus observed cadence, recovery after stillness, stop behaviour) and energy are measured on real devices (#102) and reported separately.
