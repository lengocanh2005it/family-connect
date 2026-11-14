# 09. Mobile & Pervasive Computing: Demonstrating the Course Characteristics

| Aspect | Implementation in FamilyConnect | Demo |
|---|---|---|
| **Mobility** | Phones use GPS and move between locations | Phone A moves from location 1 to location 2; B sees the marker update while A is sharing |
| **Context Awareness** | Location + time + accuracy + session state + network | The UI switches from `FRESH` to `STALE` when the location is no longer recent |
| **Adaptive Behavior** | Permission missing → use a manual place; network lost → cache/draft; weak GPS → "approximate" label | Turn off the GPS permission and still chat and post moments |
| **Ubiquitous Interaction** | Family information connects multiple devices | A checks in / posts → B sees it and comments |
| **Location-based Services** | Map, place tagging, check-in, share snapshot | Tap in the chat to open a shared location |
| **Offline / Intermittent Connectivity** | Room + outbox + reconnect | Send text offline; reconnecting creates no duplicate |
| **Privacy by Design** | User consent, session limits, visibility and server-side access | A stops sharing and B can no longer view the active location through the API |

**What sets this apart from an ordinary CRUD app:** context and environmental conditions (GPS permission, accuracy, online/offline, session time, location) change the UI behavior and the business flow.
