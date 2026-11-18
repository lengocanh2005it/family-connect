# 14. Demo Script for the Instructor

**Setting:** a family with A and B, using two Android phones.

1. **Onboarding:** A creates a FamilyConnect family and generates a QR code; B scans it (or opens the invite link) and joins.
2. **Location:** A taps Share Location for 30 minutes and the app asks for permission; B sees A's marker with the time and accuracy.
3. **Context:** A moves a short distance (or simulates GPS with the Android Emulator in a clearly labeled technical demo); B sees the location update while A's sharing mode is on. When A stops moving, the Context screen shows the update interval growing.
4. **Control:** A taps Stop Sharing; B refreshes and can no longer query the shared location.
5. **Check-in:** A picks the school and checks in manually; B sees the new event in the timeline.
6. **Moments:** A picks a photo, attaches a place and a caption; B reacts and comments.
7. **Chat:** B writes in the family chat; A replies and sends a location snapshot.
8. **Failure:** Turn off A's network and show the Context screen reacting; compose a message into the outbox; B sees the age of the old location instead of "is here now"; turn the network back on and the sync creates no duplicate.
9. **Permission:** Revoke A's GPS; the app does not crash and chat/feed keep running.
10. **Security:** Use an account from another group to try to read a private moment/location; the API rejects it.

**Demo conclusion:** it shows an application that adapts to the user's context and environmental conditions; the team does not need to dig deep into the Android OS.

---

# 15. Suggested Defense Questions and Answers

### Q1. If a member uninstalls the app, how do you locate them?

We cannot: the data source is gone. The system **does not pretend to know where that person is**; it only shows information that was updated earlier (if still permitted) together with a stale state, and the sharing session expires on the server. FamilyConnect is not parental surveillance.

### Q2. Does GPS keep running when the app is closed?

**The MVP does not promise that.** We implement foreground/manual location to keep permission control and a demonstrable product. Background sharing is an extension that requires researching location permissions, foreground services and the limits of each Android version.

### Q3. Is the app useless when GPS is off?

No. Creating a group, chat, posting moments, albums, comments and picking a place manually all keep working. Only the functions that depend on a GPS fix are disabled or switch to a fallback.

### Q4. How do you prove this is Pervasive Computing and not just a social network?

The product reacts to the context of **location, time, accuracy, connectivity and permissions**. The UI and the business flow change by themselves: stale markers, permission fallback, manual check-in, offline outbox, sharing-session expiry and multi-device context propagation.

### Q5. If a user turns sharing off while the Internet is down, does it actually stop?

The device must **stop collecting and sending new data immediately**, but the backend revoke may have to wait for the reconnect. We reduce the risk with time-limited sessions; we do not claim an instant server-side revoke while the device is offline.

### Q6. How do you keep people outside the family from seeing photos/locations?

The server checks the JWT, membership and share recipients inside the use case of every endpoint. We never send all locations to Android and merely filter markers in the UI. Storage uses private access.

### Q7. What if GPS error makes an "arrived" notification wrong?

The MVP uses **manual check-in**, with a `MANUAL` state and `UNVERIFIED` when evidence is missing. Accuracy is shown clearly. Automatic geofencing is an advanced proof of concept and is never promised to be absolutely accurate.

### Q8. Why not use AI?

The core of the problem lies in mobile context, synchronization, privacy and user interaction. The core functions need neither an AI model nor a training dataset; the solution relies on mobile APIs, rules/state machines and backend security.
