---
status: accepted
---

# End each Auth Session on logout

F01 requires a logged-out session to lose access to Family data immediately. We bind authorization to the state of an independent Auth Session so logout can end that session across access tokens and refresh tokens, including when the access JWT still has time remaining. This requires the server to consult session state when accepting credentials for a protected HTTP request or a token refresh.

Logout can locate the session using a rotated refresh token. This covers a logout request racing with token rotation or following a lost refresh response. Once logout succeeds, a token issued by a concurrent refresh can no longer authorize access or refresh.

## W1-N4 implementation

Store each Auth Session separately from its refresh token history. A rotated token's hash still identifies the session for logout. Access JWTs must identify an active Auth Session belonging to the Profile. Existing Profile data remains valid, and clients holding JWTs without a session must sign in again.

The logout transaction commit is the cutoff for authorizing credentials. HTTP requests authenticated before that commit may finish. Protected HTTP requests and new WebSocket handshakes use the same Auth verification port and check the session on each authentication. W2-B2 must stop hint delivery on sockets that are already open when their session ends or expires. See [the WebSocket ADR](0003-websocket-hints-on-fastify-esm.md).

## Open connections (W2-B2 follow-up)

A connection that outlives one request cannot rely on the per-request check, so Auth announces an ended session. After the logout transaction commits, the logout use case reports the session id to `AuthSessionEvents`, an application-layer port of the Auth module. A module that holds connections open listens there; Auth does not know who listens. The realtime gateway closes that session's sockets with close code `4001` and stops their hints at once. A session that reaches its own deadline needs no announcement: an access token never outlives its session, and the gateway closes a socket when its token expires.

The handshake checks the session before the socket exists, so a logout can commit and be announced in between. The gateway therefore registers the socket for announcements first and then checks the session once more through the Auth verification port, before the socket joins any room.

`AuthSessionEvents` is a list of listeners inside one process, not a general event bus: it carries this one fact, and Section 6.6 of the technical architecture ("no CQRS, event bus or mediator in the MVP") still holds for everything else. It is used instead of a direct call because Auth must not depend on the realtime module, which already depends on Auth.

The announcement is made only for the call that actually ends the session, never before the commit, and a failing listener cannot fail the logout. It is in-process, which fits the single API instance of the MVP. Running several instances would need a shared channel (for example PostgreSQL `LISTEN/NOTIFY`); until then each instance would close only its own sockets, and the others would fall back to token expiry, at most 15 minutes. Any future way to end a session early (for example "sign out everywhere" or account deletion) must make the same announcement.

Refresh and logout serialize on the same Auth Session row in PostgreSQL. Refresh checks session and token state under the lock, then marks the old token used and stores the replacement hash in the same transaction. A retry with a rotated token returns `401 UNAUTHORIZED`. It leaves the current token and session active so duplicate requests cannot sign the Profile out. A rotated token can still identify the session for explicit logout.

Add the session tables and constraints in one new migration. Preserve existing Profiles and merged migrations. Before deployment, check for legacy refresh rows. If there are any, confirm how to handle them before applying the required session foreign key.
