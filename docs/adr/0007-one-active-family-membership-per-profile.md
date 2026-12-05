---
status: accepted
---

# One active Family Membership per Profile

## Context

The original Family model allowed a Profile to have active memberships in several Families. That makes the private sharing boundary ambiguous because location, moments and chat are intended to describe the Profile's one Family. Application checks alone also allow two concurrent create or claim requests to establish conflicting memberships.

## Decision

A Profile may have at most one active Family Membership at a time. Inactive memberships remain as history and grant no access. A Profile whose membership is inactive may create a Family or join a Family, including rejoining the Family whose membership became inactive.

The database enforces the invariant with a partial unique index on `family_members(user_id)` for rows whose `status` is `ACTIVE`. Create, claim and future leave/remove operations lock the Profile row in their transaction before reading or changing membership state. Application checks return `409 ALREADY_IN_FAMILY` with `Already belongs to a Family` when another active membership already exists. A database unique-constraint race maps to the same response.

Rejoining through a Family Invite reactivates the existing membership row when one exists, assigns the `MEMBER` role, clears its temporary status fields and marks the invite used in the same transaction. A Profile that is already active in another Family leaves the invite unused. A concurrent pair of claims or creates can produce one successful operation and one `ALREADY_IN_FAMILY` conflict, with no partial data from the rejected operation.

`GET /families` keeps its array response for client compatibility, but the array contains zero or one active Family. Android hides Create and Join when it knows the Profile has a Family, refreshes the list after an `ALREADY_IN_FAMILY` response and treats the server as authoritative.

Leave and remove flows are outside this decision's implementation scope. Their contract is to make the membership inactive in the same Profile-locked transaction so a later create or join can proceed after the change commits. A migration must detect duplicate active memberships and stop before creating the partial unique index. It must not select a Family or deactivate existing data automatically.

## Consequences

- Family-scoped sharing has one unambiguous active boundary per Profile.
- Database enforcement closes the race between concurrent requests while inactive history remains available for audit and rejoin.
- Existing clients can keep using `GET /families`, but Android and the API tests must stop assuming multiple active Families.
- Deployments with duplicate active memberships require an explicit data decision before the migration can complete.

## Alternatives considered

- Store one `family_id` directly on `profiles`. This loses the existing membership history shape and makes per-Family role, status and rejoin history harder to represent.
- Check only in the application. This does not protect against concurrent requests.
- Add an unconditional unique constraint on `user_id`. This prevents historical inactive rows and blocks rejoining a previous Family.
