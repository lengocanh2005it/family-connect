---
status: accepted
---

# Keep Family creation keys after dissolution

An Android client can retry a Family creation after missing the response, even after the Family has been dissolved. Store creation records separately, keyed by the original Profile and request ID. Keep the used key until the Profile is deleted so a delayed retry cannot recreate a dissolved Family or restore a membership.

Commit the Family, its active OWNER membership and the creation record in one transaction. The original creator identifies the request for deduplication, while the caller's current active Family Membership controls whether the retry can return the Family.
