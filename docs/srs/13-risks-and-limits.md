# 13. Risks, Limits and Mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Android limits background GPS | No continuous updates while the app is in the background | The MVP is foreground/manual only; F24 is optional |
| Approximate location, GPS error | False positives for check-in/geofence | Show accuracy; manual/unverified; never overclaim |
| Lost real-time events | The UI does not yet show a new message/post | Fetch on resume, pagination and reconnect recovery |
| A revoke while the receiver is offline | The receiving client still holds an old cache | The API blocks access at once, the cache is purged on reconnect; the offline limit is stated openly |
| GPS leaking through photos | Location exposed beyond the user's intent | Attaching a location is opt-in, handle EXIF, private storage |
| Scope exceeds what the 3-week build allows | Many modules left incomplete | P0 first; F20/F23/F24 and the extras F25–F27 optional. One active Family per Profile is an MVP invariant, not an optional limit. |
| The map tile service (OpenFreeMap) is down or slow | The map background is empty | Tiles are cached on the phone (64 MB); no API key or billing is involved |
| Measuring a route sends the coordinates of two people to the public OSRM server | A third party receives positions, without names; the service promises no availability | Only after a tap and only for a member who is sharing; a straight line is the fallback. For a public release: run our own route server or say it in the privacy text |
| Personal data / minors | Legal/ethical risk | Clear consent, demo with synthetic/test users, retention, no coercive tracking |

## 13.1. What is NOT promised

- The team cannot know exactly whether a user uninstalled the app or turned off GPS merely because no signal arrives.
- No protection against uninstalling, force-stopping, turning off permissions or turning off the Internet.
- No secret tracking and no remote enabling of location sharing.
- No guarantee of a location refresh every X seconds in the background/Doze.
- No commitment to always-on geofencing, always-delivered push, or SOS as a replacement for emergency services.
- No automatic account deletion: a request is recorded and an operator handles it by hand (ADR 0008).
- Screenshots or data that a recipient has already exported outside the system cannot be deleted.
- Not a public-ready product for children until legal, consent, retention and store-policy review are done.
