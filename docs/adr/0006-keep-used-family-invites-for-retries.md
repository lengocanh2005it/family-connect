---
status: accepted
---

# Keep used Family Invites for retries

A Profile can join a Family, lose the response, and retry after the Family Invite expires. Record `claimed_by` and `used_at` in the same transaction that creates the Family Membership. The claimant identifies who used that specific invite, even when multiple Profiles have joined with different tokens. A retry reads the current Family and role only when the caller is the original claimant and their Family Membership is still active.

Keep used Family Invites for the lifetime of their Family. Deleting a Profile clears its `created_by` or `claimed_by` references and preserves `used_at`. An unused invite becomes unavailable when its issuing Profile is deleted. A used invite still supports retries by its active claimant after the issuer is deleted. Dissolving the Family deletes its invites.
