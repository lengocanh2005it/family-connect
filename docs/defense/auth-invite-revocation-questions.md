# Cross-review: auth, invite and revocation (W4-B3)

Reviewer: Văn Bảo. Code author: Ngọc Anh. Refs #59.

Scope: everything under `api/src/modules/auth/` and the invite, membership and lifecycle code under
`api/src/modules/family/`. First pass on `main` at `c9a8740` (1 Dec 2026). Every answer and finding
below was re-checked against `main` at `a24ee992` (21 Dec 2026). Paths are relative to `api/`.
Code is cited by file and symbol, and tests by their `it(...)` name, because line numbers go stale.

**On `main`:**
- Accounts: register, login, refresh, logout, `GET/PATCH /me`, `JwtAuthGuard` and `FamilyAccessPolicy`.
- Families: create a Family (`requestId`), list families and members.
- Invites: create a Family Invite, preview, claim, list and revoke.
- Lifecycle: leave with Owner transfer, dissolve, and remove a member with revocation of shares,
  recipients and conversations.
- Rate limiting on the auth and invite routes, and realtime eviction on membership loss.

**Still open:** findings F1 (accepted), F2 (`refresh` has no rate limit), F3, F5, F6 and F7, none of
which was fixed between 1 and 21 Dec, and F8 and F9, found on 24 Dec.

---

## Defense questions

### Q1. How do refresh tokens work, and what stops two parallel refreshes from both succeeding?

- **Storage.**
  - The refresh token is 32 random bytes in base64url (`createRefreshToken` in
    `src/modules/auth/application/auth.use-cases.ts`).
  - Only its SHA-256 hash is stored (`refresh_tokens.token_hash @unique`), so a database leak gives
    no usable token.
  - An unsalted hash is fine because the input has 256 bits of entropy.
- **Rotation runs in one transaction**
  (`rotate` in `src/modules/auth/infrastructure/prisma-auth.repository.ts`):
  1. `lockSession` takes `SELECT ... FOR UPDATE` on the `auth_sessions` row.
  2. The token is re-read under the lock. It is refused if it is already rotated (`rotated_at`), the
     session has ended, or the session has expired.
  3. The old token gets `rotated_at` and the new hash is inserted, in the same transaction.
- **Two concurrent refreshes with the same token** queue on the session row lock. The second one sees
  `rotated_at` and gets `401`.
  - Test: `auth.e2e-spec.ts` › "rotates once after the access JWT expires and leaves the replacement
    valid". It asserts exactly `[200, 401]` and that the replacement still refreshes.
- **A replayed rotated token** returns `401` but does **not** end the session on the server (ADR 0004),
  so a duplicate request cannot end it. Finding F1 covers the trade-off.
  - A lost response is different: the app keeps only the old token, its next refresh gets `401`, and
    the app signs the user out on that phone and clears its saved data. Finding F8 covers this.

### Q2. After logout the access JWT still has up to 15 minutes left. Can it still read family data?

No. Every request checks the session, not only the JWT signature.

- **The JWT.** It carries `sub` (Profile) and `sid` (Auth Session) and is signed with HS256. The
  algorithm is pinned on both sign and verify
  (`src/modules/auth/infrastructure/jwt-access-token.codec.ts`), so `alg: none` and algorithm
  confusion are rejected.
- **The session check.**
  - `VerifyAccessToken.authenticate` verifies the JWT, then calls `isActive(sessionId, userId, now)`.
    `isActive` needs `ended_at IS NULL` and `expires_at > now`.
  - `JwtAuthGuard` and the WebSocket handshake use the same verifier.
- **Logout** takes the same session row lock and sets `ended_at` (`endSession`).
  - It also accepts an already rotated token, so a logout that races a refresh still ends the session.
  - Test: `auth.e2e-spec.ts` › "ends the matching session via a rotated token even when logout races
    a refresh". After logout, the refresh issued during the race gets `401` over HTTP, and so does its
    access token.
- **Cost:** one primary-key lookup per request, which is fine at this project's size.
- **Open WebSockets** are closed with `4001` when the session ends or the token expires, and are
  evicted from Family rooms on membership loss (Finding F4).

### Q3. Which Argon2 parameters do you use, and can an attacker tell whether an email is registered?

- **Parameters:** Argon2id with 19 MiB memory, 2 iterations and parallelism 1
  (`src/modules/auth/infrastructure/argon2-password-hasher.ts`).
  - This is the first Argon2id setting in the OWASP Password Storage Cheat Sheet.
  - It matches `docs/srs/06-technical-architecture.md`.
- **Login does not leak which emails exist.**
  - For an unknown email, `verify` still runs Argon2 against a dummy hash made at startup
    (`onModuleInit`), so timing does not reveal it.
  - Login returns the same `401` for a wrong password and for an unknown email.
  - Test: `auth.e2e-spec.ts` › "normalizes registration fields, preserves the password, and maps
    duplicate and invalid credentials".
- **Password rule:** register requires 8–128 code points with no composition rules, following the
  NIST SP 800-63B minimum for user-chosen passwords.
- **Registration does reveal that an email exists.** A duplicate email returns
  `409 EMAIL_ALREADY_EXISTS`. The spec asks for this so the app can show a clear message.
  - The `REGISTER_IP` rate limit (10 per hour) caps how fast this can be probed. It does not remove
    the signal.
  - The honest answer for the jury: login does not leak which emails exist, but register does, by
    product choice.

### Q4. How is a Family Invite token generated and stored, and how long does it live?

- **Generation.** 80 bits from `crypto.randomBytes(10)`, encoded as 16 Crockford Base32 characters
  (`generateToken` in `src/modules/family/application/create-family-invite.use-case.ts`). 16 × 5 bits
  = 80 bits, so every bit is used and there is no modulo bias.
- **Normalization.** `normalizeFamilyInviteToken` (`family-invite-token.ts`) accepts lowercase and
  dashes, and maps `O→0` and `I/L→1`. This is how a code typed from the QR screen or the link still
  matches.
- **Storage.**
  - Only the SHA-256 hash is stored (`family_invites.token_hash @unique`).
  - The raw token appears only in the `201` response. `main.ts` builds `FastifyAdapter` with no
    logger, so the token is not logged.
- **TTL.** Optional `ttl` in whole seconds: default 900, range 60–3600, anything else returns `400`
  (`familyInviteTtl`). The expiry comes from the server `Clock`, never from the client.
- **Why 80 bits is enough.**
  - Guessing a live token takes about 2^79 tries on average, and an invite lives at most one hour.
  - Preview and claim are also rate limited per IP and per Profile (`INVITE_PREVIEW_*` and
    `INVITE_CLAIM_*` in `src/shared/rate-limit-policies.ts`).
- **Retries.** Retrying a lost create response makes a second, independent invite, as the spec says.

### Q5. A user from another family guesses a `familyId`. What does the API return, and how do you know it is enforced?

- **The response is `404 NOT_FOUND`,** with the same body as for a family that does not exist, so the
  ID's existence is not revealed. `FamilyAccessPolicy.requireAccessible` turns `null` from a
  membership-scoped query into `NotFoundError`.
- **The check is part of the query.** The membership predicate (`user_id = caller` and
  `status = 'ACTIVE'`) is inside the query itself, for example `lockActiveMemberRole` and
  `findActiveMembershipRole` in `prisma-family.repository.ts`. There is no gap between loading the
  family and checking access.
- **Owner-only routes** (invite create, list and revoke; remove; dissolve):
  - an outsider and a missing family get `404`;
  - only an active `MEMBER` gets `403`, because a member already knows the family exists.
- **Tests:**
  - `family.e2e-spec.ts` › "returns the same not-found response for an outsider and a missing family";
  - "refuses Family Invite creation by an outsider or a Member";
  - "refuses list and revoke to Members (403) and outsiders or missing resources (404)";
  - "lists only active members and refuses outsiders or revoked memberships";
  - `family-lifecycle.e2e-spec.ts` › "outsider gets the protected 404 from leave, dissolve and remove".
- **How we know the tests can fail.** AGENTS.md requires each outsider test to be proven able to fail
  by removing the check once. #336 did this for family access with mutation-checked tests.

### Q6. What happens if the Owner loses ownership at the same moment they create an invite?

- **The locks.** `CreateFamilyInviteUseCase` reads the caller's role through `lockActiveMemberRole`,
  in the same transaction as the insert. That method:
  1. locks the `families` row `FOR UPDATE`;
  2. locks the caller's `profiles` row `FOR UPDATE`;
  3. reads the `ACTIVE` membership `FOR SHARE`.

  This is the same Family → Profile order that leave, remove, dissolve and claim use.
- **The outcome.** A concurrent transaction that deactivates the Owner either:
  - waits for the invite to commit; or
  - commits first. Then the role read returns nothing and the request gets `404`.
- **Tests:**
  - `family.e2e-spec.ts` › "refuses a Family Invite when the Owner's concurrent deactivation commits
    first";
  - `family-lifecycle.e2e-spec.ts` › "invite creation racing dissolve respects the Family-first lock
    order".

### Q7. How is `POST /families` made safe to retry?

- **The key.** The client sends a `requestId` (UUID). `reserveCreation` inserts
  `(profile_id, request_id)` with `skipDuplicates`. The composite primary key makes a concurrent
  duplicate wait and then lose.
- **The winner** creates the Family and the Owner membership in the same transaction
  (`CreateFamilyUseCase`).
- **A retry:**
  - with the same name returns the same family;
  - with a different name returns `409 REQUEST_ID_CONFLICT`;
  - after the caller lost access, returns `404`.
- **Key history.** Keys survive dissolution (ADR 0005), so a late retry cannot recreate a dissolved
  family.
- **Scope.** The key is scoped to the caller, so another user cannot replay or probe someone else's
  `requestId`.
- **Tests:** `family.e2e-spec.ts` › "creates one Family and one active Owner for a concurrent retry"
  and "replays after transfer and refuses after access loss or dissolution".

### Q8. Two people claim the same invite at once, or a claim races a removal. What happens?

`ClaimFamilyInviteUseCase` runs one `ReadCommitted` transaction:

1. **Find the Family** from the token hash, with an unlocked read.
2. **Take the locks** in the same Family → Profile → invite order as the lifecycle use cases, so a
   claim racing leave, remove or dissolve cannot deadlock.
3. **Re-check the invite** under the locks:
   - unknown token: `404`;
   - already used, unless the caller claimed it and is still an active member:
     `409 INVITE_ALREADY_USED`;
   - revoked, expired, or its creator deleted: `410 INVITE_UNAVAILABLE`;
   - the caller is active in another Family: `409 ALREADY_IN_FAMILY` (ADR 0007, one active Family
     per Profile);
   - the caller is already active in this Family: `409 ALREADY_FAMILY_MEMBER`.
4. **Write**, in the same transaction:
   - the membership insert;
   - the restored group-chat membership (`MembershipReactivationPort.reactivate`);
   - the invite's `used_at`;
   - the `MEMBER_JOINED` notification.

Edge cases:
- **The same Profile retries after a lost response, while still an active member.** It gets the
  Family back without joining twice (ADR 0006 keeps used invites for this). Preview, by contrast,
  always says "already used".
- **Hints are sent after commit,** best effort, and never fail a join that succeeded.
- **Expiry is checked again after the insert,** so an invite that expires while the claim waits on a
  lock is refused.

Tests:
- `family.e2e-spec.ts`:
  - "lets only one Profile join when they claim the same Family Invite concurrently";
  - "allows only one of two Family claims to win for the same Profile";
  - "returns 410 when an unused Family Invite expires while a concurrent membership wins";
  - "revokes an outstanding invite once, then claim returns 410".
- `family-lifecycle.e2e-spec.ts`:
  - "invite claim racing remove serializes on the Family lock without deadlock";
  - "invite claim racing leave of the same profile leaves one consistent membership";
  - "invite claim racing dissolve ends with the Family dissolved and no deadlock".

### Q9. A member is removed. What do they lose, and when?

`RemoveFamilyMemberUseCase` and `LeaveFamilyUseCase` share one transaction shape:

1. **Lock** the Family, then the Profiles in UUID order.
2. **Check replay** by `requestId`, before any membership check. A retry after a successful remove
   still returns `204`.
3. **Check access.**
   - On remove, only the Owner may act, and only on an active `MEMBER`. The Owner cannot remove
     themselves.
   - The Owner leaves only with a transfer to an active Member, or by dissolving the Family.
4. **Revoke:** `MembershipRevocationPort.revoke`.
5. **Set the membership `INACTIVE`.**
6. **Record the command** and queue a `REALTIME_EVICT` cleanup task.

Steps 4–6 commit together.

What step 4 revokes:
- the implementation is `MembershipRevocationCoordinator`, which calls each module's own repository
  port on the caller's transaction;
- it stops the Profile's active location shares in the Family;
- it removes the Profile from every selected-recipient list;
- it stamps `left_at` on their conversation memberships.

If any step fails, the whole revocation rolls back. There is no half-removed member.

When each access ends:
- **REST** is refused on the next request. Every read is membership-scoped (Q5), so the same JWT stops
  working at once.
- **Realtime:**
  - the cleanup worker calls `RealtimeEvictionPort.evictFromFamily` after commit;
  - until then, the hub re-checks access at each delivery and fails closed.
- **Direct conversations** with a departed member stay archived. A rejoin opens a new one (see the
  chat walkthrough).

Tests:
- `family-lifecycle.e2e-spec.ts`:
  - "owner remove revokes the member; guards protect owner, self, inactive and outsider targets";
  - "member leave revokes shares, recipients and conversations, then replays idempotently";
  - "group chat access stops immediately after leave";
  - "two concurrent removes leave one INACTIVE membership and one cleanup task".

---

## Findings

Nothing here is fixed in this PR. Severity is the reviewer's opinion.

### F1. No refresh-token reuse detection (accepted risk)

- **Behaviour.** `rotate` returns `null` for a rotated token and leaves the session active.
- **The risk.** An attacker steals a refresh token and uses it first. The real user's next refresh
  fails with `401`, but the attacker's new token stays valid until that session is logged out or its
  30 days end (`SESSION_LIFETIME_MS`).
- **Guidance.** The OAuth 2.0 Security Best Current Practice (RFC 9700) recommends ending the session
  when a rotated token is reused. ADR 0004 chose not to, so a duplicate request cannot sign the user
  out.

**Severity: medium, accepted.** Say this openly at the defense.

A possible middle ground: end the session only when a rotated token is replayed more than a few
seconds after it was rotated.

### F2. Rate limiting (built for auth and invites; `refresh` has no policy)

- **What is built.** `src/shared/rate-limit.guard.ts`, with these policies in `rate-limit-policies.ts`:
  - `REGISTER_IP`;
  - `LOGIN_IP` and `LOGIN_EMAIL`;
  - `INVITE_CREATE_PROFILE`;
  - `INVITE_PREVIEW_IP` and `INVITE_PREVIEW_PROFILE`;
  - `INVITE_CLAIM_IP` and `INVITE_CLAIM_PROFILE`.
- **Gap 1: `refresh` has no policy.** Guessing a refresh token is bounded only by its 256-bit entropy
  and the rotation lock (Q1).
- **Gap 2: the counters are in-memory.** `RateLimiter` keeps them in a `Map` per process. This is
  correct on the single VPS instance. A second API instance would need a shared store.

**Severity: low remaining (was high).**

### F3. Login password has no maximum length

- **Behaviour.** `LoginRequestDto.password` accepts any length (`minLength: 1` only). Only Fastify's
  1 MiB body limit applies.
- **Impact.** Argon2 pre-hashes long input, so the cost is small. Still, there is no reason to accept
  more than the 128 code points register allows.

**Severity: low.** Fix: use the same `{1,128}` bound.

### F4. Open WebSockets after logout or removal (addressed)

- **During the upgrade,** the JWT is checked.
- **Afterwards,** `HintsGateway` closes the socket with `4001`:
  - on `AuthSessionEvents.onSessionEnded` ("Session ended");
  - when its token expires ("Token expired", `expelWhenTokenExpires`).
- **Membership loss** evicts the Profile from Family rooms through
  `RealtimeEvictionPort.evictFromFamily`, which the family cleanup worker calls after the revocation
  commits.
- **Between commit and eviction,** the hub re-checks access at each delivery and fails closed.
- **Residual leak.** Hints carry IDs only and the follow-up REST call is checked, so at most "something
  changed" leaks.

**Severity: low, addressed.**

### F5. `JWT_SECRET` has no minimum strength check

- **Behaviour.** `requireEnv("JWT_SECRET")` in `auth.module.ts` only checks that the value is not
  empty.
- **The risk.** An HS256 secret that is short can be brute-forced offline from any issued JWT.

**Severity: medium for production.** Fix: refuse to start when the secret is shorter than 32 bytes,
and generate it with `openssl rand -base64 48` in the deploy notes. This matters for #62, the final
deploy.

### F6. `FamilyAccessPolicy.requireAccessible` trusts the caller to scope the query

- **Behaviour.** `requireAccessible<T>(scopedQuery: Promise<T | null>)` accepts any promise. A comment
  says the query must apply the membership predicate, but nothing enforces it.
- **The risk.** A new use case that passes an unscoped `findUnique` would compile, and would pass unit
  tests that use a fake.

**Severity: low, design risk.** Mitigations:
- the route-wide outsider suite (`route-security.e2e-spec.ts`, #272/#284);
- the mutation-checked tests (#336);
- the authorization review of every route (#58, [route-authorization.md](../testing/route-authorization.md)).

Reviewers should check every new `requireAccessible(...)` call.

### F7. Ended sessions and rotated tokens are never deleted

- **Behaviour.** `auth_sessions` and `refresh_tokens` only grow. Every refresh adds a row, and the
  retention job (#51) does not touch either table.
- **Impact.** Harmless at demo scale.

**Severity: low.** Fix: add expired sessions to the retention job. Deleting an `auth_sessions` row
cascades to its tokens (`onDelete: Cascade`).

### F8. A lost refresh response signs the user out on that phone

- **Behaviour.** The server rotates the token and commits, but the response never arrives. The app
  still has the old token, so its next refresh gets `401`, and it signs out and clears its saved data,
  with any message or post that was still waiting to be sent.
- **How likely.** Rare: the connection must drop in the short time between the commit and the response,
  at most about once per 15 minutes of use.

**Severity: low, accepted for `v1.0.0`.** Fix: accept a token that was rotated a few seconds ago once
more. That weakens single use, so it needs its own review (see F1).

### F9. An invite outlives its creator's membership

- **Behaviour.** An Owner who transfers the Family and leaves can still use, or hand on, an unused
  invite created before leaving, until it expires (15 minutes by default, 1 hour at most).
- **Mitigation.** The new Owner can revoke open invites through the API, and can remove the member.

**Severity: low.** Fix: revoke the open invites of a member in the leave and remove transaction.

---

## Changes since the first pass (1 Dec)

- **Q4:** invite claim and preview have landed, so Q4 no longer describes them as future work.
  - Claim is now its own question, Q8.
  - Q4 adds token normalization.
- **Q6 updated.** The first pass described a single `FOR KEY SHARE ... FOR SHARE` query. On `main`
  the code takes `FOR UPDATE` on the Family and Profile rows, then `FOR SHARE` on the membership, in
  the global lock order.
- **Q9 is new.** It covers what revocation removes and when each access ends.
- **Tests and code** are cited by test name and symbol instead of line numbers. Every name was
  checked with `git grep` on `a24ee992`.
- **F2 and F4** were updated to what is built. F2 adds the note that the counters are in-memory.
- **F3, F5, F6 and F7** are unchanged and still open.
- **F8 and F9 are new** (24 Dec): found in a read of the code before `v1.0.0-rc7`.
