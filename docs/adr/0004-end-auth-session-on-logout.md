---
status: accepted
---

# End each Auth Session on logout

F01 requires a logged-out session to lose access to Family data immediately. We bind authorization to the state of an independent Auth Session so logout can end that session across access tokens and refresh tokens, including when the access JWT still has time remaining. This requires the server to consult session state when accepting credentials for a protected HTTP request or a token refresh.

Logout can locate the session using a rotated refresh token. This covers a logout request racing with token rotation or following a lost refresh response. Once logout succeeds, a token issued by a concurrent refresh can no longer authorize access or refresh.
