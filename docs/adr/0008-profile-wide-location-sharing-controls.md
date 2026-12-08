---
status: accepted
---

# Profile-wide location sharing controls

Issue #49 keeps ShareSession lifetimes independent of Auth Sessions. A Profile may share from several devices, so ending one Auth Session preserves existing ShareSessions until they expire or are revoked. Settings explains ongoing sharing and offers an explicit action to stop all sharing before signing out of the current Auth Session. This preserves the session-scoped logout decision in ADR 0004 and the Profile's control over sharing on its other devices.

Stop All Sharing revokes all existing ShareSessions owned by the authenticated Profile in one atomic server operation. It is safe to retry and applies across devices. A later explicit action may create a new ShareSession. Centralizing revocation closes the gap left by device-local knowledge and partial failure between individual stop requests.

Each confirmed Stop All Sharing action has its own command ID, scoped to the Profile. The first successful execution atomically records the command result and revokes the sessions existing at its execution point. A retry returns that recorded result, preserving sessions explicitly created after the original operation. This keeps a delayed retry consistent with subsequent consent on another device.

For Stop All Sharing and Sign Out, the device immediately stops local location capture and uploads, persists the pending command and retains the Auth Session credentials until the server confirms revocation. On failure, Settings reports that stopping is unconfirmed and offers retry or an explicit Sign Out Only action with an explanation that server-side shares may remain active. Once revocation is confirmed, sign-out uses the existing Auth Session flow.

The privacy overview reports active ShareSessions and the current Family Members permitted to view each session. Its viewer list represents permission. Membership changes and the session's audience rules determine the current viewers.

A Family-wide Audience is evaluated when the location is read. A member who joins while the ShareSession remains active is included. A member who leaves or is removed loses access immediately. A selected-recipient audience remains limited to its recorded recipients who are active Family Members. The viewer list is deduplicated across sessions.

An offline pending Stop All Sharing command blocks starting a new local share until the server confirms the command. The pending command survives app restart and is retried with the same Profile-scoped command ID. This prevents a new session from being mistaken for consent that predates the user's stop request.

Data Deletion Request submission requires an explicit confirmation that names the Profile and associated personal data and explains manual processing. The app reports receipt only after the server responds. A failed or offline submission remains unconfirmed and can be retried. One pending request exists per Profile, and a resolved request may be followed by another request while the Profile remains.

Location revoke operations remain available to supported authenticated clients even when the minimum app version guard would reject ordinary business routes. Ownership, membership and input validation still apply. The Settings leave flow delegates to the Family management rules: a Member confirms leaving, while an Owner transfers ownership or dissolves the Family before leaving.

See [issue #49](https://github.com/lengocanh2005it/family-connect/issues/49) and [ADR 0004](0004-end-auth-session-on-logout.md).

The privacy API is Profile-scoped. `GET /me/privacy` returns active sessions, audience rules, current viewer IDs and display names, and `updatedAt`. `POST /me/sharing/stop-all` accepts a client-generated command ID and returns `204` for the first execution and a valid retry, including when no session remains. `POST /me/deletion-requests` accepts a client-generated request ID and deduplicates one pending request for that Profile. All three routes require an active Auth Session.

Keep Stop All Sharing command records and Data Deletion Request records for the lifetime of the Profile. A delayed retry must still resolve to its original execution after a new sharing session starts or a deletion request is resolved. This follows the lifetime approach used for Family creation keys in ADR 0005. The Profile deletion process handles removal of these records.

Data Deletion Requests use `PENDING` and `RESOLVED`. The submission payload contains a UUID request ID, and manual processing handles resolution. A retry of a resolved request ID returns the original request. A fresh ID may create a new pending request once the previous request is resolved. The Profile remains usable while processing is pending.

Revocation blocks access to the session's location samples immediately. Sample cleanup follows the existing retention policy, allowing the stop transaction to finish independently of cleanup. Viewer names come from the current Profile records on each read. The sharing Profile is excluded from its own viewer list. The overview represents current access.
