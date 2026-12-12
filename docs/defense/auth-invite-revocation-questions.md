# Cross-review: auth, invite and revocation (W4-B3)

Reviewer: Văn Bảo. Code author: Ngọc Anh. Refs #59.

Scope: everything under `api/src/modules/auth/` and the invite and membership code under
`api/src/modules/family/`, read line by line on `main` at `c9a8740` (1 Dec 2026). Line numbers
point at that commit unless a section says it was re-checked. The invite claim, preview and
revocation, leave/transfer/remove, rate limiting and realtime eviction answers were re-checked
on `main` at `cb0a0b2` (12 Dec 2026) when this consolidation was refreshed for merge.
Paths are relative to `api/`.

**On `main`:** register, login, refresh, logout, `GET/PATCH /me`, `JwtAuthGuard`,
`FamilyAccessPolicy`, create Family (`requestId`), list families and members, create Family
Invite (`POST /families/:id/invites`), invite preview and claim, invite revocation, leave with
Owner transfer, dissolve Family, remove member with share/conversation revocation, rate limiting
on the auth and invite routes, and realtime eviction on membership loss.

**Still open from the original list:** `refresh` has no rate-limit policy (Finding F2). Everything
else above was "not built yet" in the first pass and has since landed; the schema columns
`family_invites.used_at` / `revoked_at` and `FamilyMemberStatus.INACTIVE` are now written by the
claim, revocation and lifecycle use cases.

---

## Defense questions

### Q1. How do refresh tokens work, and what stops two parallel refreshes from both succeeding?

- The refresh token is 32 random bytes in base64url (`src/modules/auth/application/auth.use-cases.ts:17`).
  Only its SHA-256 hash is stored (`auth.use-cases.ts:15-16`; `refresh_tokens.token_hash @unique`,
  `prisma/schema.prisma:50`). A database leak gives no usable token. An unsalted hash is fine
  because the input has 256 bits of entropy.
- Rotation runs in one transaction (`src/modules/auth/infrastructure/prisma-auth.repository.ts:116-152`).
  It finds the token's session, takes `SELECT ... FOR UPDATE` on that `auth_sessions` row
  (`prisma-auth.repository.ts:180-192`), then re-reads the token under the lock and refuses it if it
  is already rotated, the session has ended or the session has expired (`:131-137`). It sets
  `rotated_at` on the old token and inserts the new hash in the same transaction (`:143-149`).
- Two concurrent refreshes with the same token queue on the session row lock. The second sees
  `rotated_at` and gets `401`. Test: `test/auth.e2e-spec.ts:315` asserts exactly `[200, 401]` and that
  the replacement still works.
- By design (ADR 0004, `docs/adr/0004-end-auth-session-on-logout.md:17`), a replayed rotated token
  returns `401` but does **not** end the session, so a lost response or a duplicate request cannot
  sign the user out. Finding F1 covers the trade-off.

### Q2. After logout the access JWT still has up to 15 minutes left. Can it still read family data?

No. Every request checks the session, not only the JWT signature.

- The JWT carries `sub` (Profile) and `sid` (Auth Session) and is signed with HS256. The algorithm is
  pinned on both sign and verify (`src/modules/auth/infrastructure/jwt-access-token.codec.ts:15-33`),
  so `alg: none` and algorithm confusion are rejected.
- `VerifyAccessToken.authenticate` (`auth.use-cases.ts:127-137`) verifies the JWT, then calls
  `isActive(sessionId, userId, now)` (`prisma-auth.repository.ts:167-178`), which needs
  `ended_at IS NULL` and `expires_at > now`. `JwtAuthGuard` (`src/modules/auth/presentation/jwt-auth.guard.ts:18-26`)
  and the WebSocket handshake (`src/modules/realtime/presentation/jwt-ws.adapter.ts:30-39`) use the
  same verifier.
- Logout takes the same session row lock and sets `ended_at` (`prisma-auth.repository.ts:154-165`).
  It also accepts an already-rotated token, so logout that races a refresh still ends the session.
  Test: `test/auth.e2e-spec.ts:352` checks that HTTP returns 401 and the WebSocket handshake is refused
  after logout, including when logout races a refresh.
- Cost: one primary-key count per request, which is fine at this project's size.
- Open WebSockets are expelled when the session ends or the token expires, and evicted from
  Family rooms on membership loss (Finding F4).

### Q3. Which Argon2 parameters do you use, and can an attacker tell whether an email is registered?

- Argon2id with 19 MiB memory, 2 iterations and parallelism 1
  (`src/modules/auth/infrastructure/argon2-password-hasher.ts:17-24`). This is the first Argon2id
  setting in the OWASP Password Storage Cheat Sheet, and it matches
  `docs/srs/06-technical-architecture.md:20`.
- Login timing: for an unknown email, `verify` still runs Argon2 against a dummy hash made at startup
  (`argon2-password-hasher.ts:13-15, 26-32`). Login returns the same `401` for a wrong password and for
  an unknown email (`auth.use-cases.ts:67-73`). Test: `test/auth.e2e-spec.ts:273-279`.
- Register requires 15–128 code points with no composition rules
  (`src/modules/auth/presentation/dto/auth.dto.ts:18-28`), following NIST SP 800-63B.
- **Registration does reveal that an email exists.** A duplicate email returns `409 EMAIL_ALREADY_EXISTS`
  (`auth.use-cases.ts:49-53`). The spec asks for this (`docs/srs/07-database-design.md:80`) so the app
  can show a clear message. Rate limiting (Finding F2) caps how fast this can be probed; it does
  not remove the signal.
  The honest answer for the jury: login does not leak which emails exist, but register does, by
  product choice.

### Q4. How is a Family Invite token generated and stored, and how long does it live?

- It is 80 bits from `crypto.randomBytes(10)`, encoded as 16 Crockford Base32 characters
  (`src/modules/family/application/create-family-invite.use-case.ts:13-23`). 16 × 5 bits = 80 bits, so
  every bit is used and there is no modulo bias.
- Only the SHA-256 hash is stored (`create-family-invite.use-case.ts:55`; `family_invites.token_hash @unique`,
  `prisma/schema.prisma:100`). The raw token appears only in the `201` response
  (`src/modules/family/presentation/family.controller.ts:156-161`). Fastify request logging is off
  (`src/main.ts:16-19` uses `new FastifyAdapter()` with no logger), so the token is not logged.
- TTL: optional `ttl` in whole seconds, default 900, range 60–3600, anything else returns `400`
  (`create-family-invite.use-case.ts:12, 39-46`). The expiry comes from the server `Clock`, never from
  the client.
- Why 80 bits is enough: guessing a live token takes about 2^79 tries on average, and an invite lives
  at most one hour. Claim is rate limited per IP and per Profile (`INVITE_CLAIM_IP`,
  `INVITE_CLAIM_PROFILE` in `src/shared/rate-limit-policies.ts`, re-checked at `cb0a0b2`).
- Single use and expiry are enforced at **claim** (`ClaimFamilyInviteUseCase`,
  `src/modules/family/application/claim-family-invite.use-case.ts`, re-checked at `cb0a0b2`): one
  transaction under a Family → Profile → Invite lock order marks the invite used in the same
  transaction as the membership insert. Another Profile claiming it gets
  `409 INVITE_ALREADY_USED`; a Profile already active in that Family gets
  `409 ALREADY_FAMILY_MEMBER`; expired or revoked invites are unavailable. A retry by the Profile
  that already claimed returns the Family without joining twice. Retrying a lost create response
  makes a second, independent invite, as the spec says
  (`docs/srs/04-specs-account-family.md:52`).

### Q5. A user from another family guesses a `familyId`. What does the API return, and how do you know it is enforced?

- `404 NOT_FOUND`, with the same body as for a family that does not exist, so the ID's existence is
  not revealed. `FamilyAccessPolicy.requireAccessible` turns `null` from a membership-scoped query into
  `NotFoundError` (`src/modules/family/application/family-access.policy.ts:18-23`).
- The membership predicate (`user_id = caller` and `status = 'ACTIVE'`) is inside the query itself,
  for example `src/modules/family/infrastructure/prisma-family.repository.ts:20-22, 70-81, 150-171`.
  There is no gap between loading the family and checking access.
- For invites, an outsider and a missing family both get `404`. Only an active `MEMBER` of that family
  gets `403` (`create-family-invite.use-case.ts:49-52`), because a member already knows the family
  exists.
- Tests: `test/family.e2e-spec.ts:794` (outsider and missing family get the same 404), `:356` (invite:
  outsider 404, member 403, no row written), `:635` (member list refuses outsiders and revoked members),
  `:774` (a membership set to INACTIVE is refused on the next request with the same JWT).
- AGENTS.md requires each outsider test to be proven able to fail by removing the check once.

### Q6. What happens if the Owner loses ownership at the same moment they create an invite?

- The use case reads the caller's role with `FOR KEY SHARE OF families, profiles FOR SHARE OF
  family_members` (`prisma-family.repository.ts:37-53`), in the same transaction as the insert
  (`create-family-invite.use-case.ts:47-66`). A concurrent transaction that deactivates the Owner either
  waits for the invite to commit, or, if it committed first, the role read returns nothing and the
  request gets `404`.
- Test: `test/family.e2e-spec.ts:381` holds an uncommitted `status = INACTIVE` update, waits until the
  invite request blocks on it, commits, and expects `404`.

### Q7. How is `POST /families` made safe to retry?

- The client sends a `requestId` (UUID). `reserveCreation` inserts `(profile_id, request_id)` with
  `skipDuplicates` (`prisma-family.repository.ts:83-94`). The primary key `@@id([profile_id, request_id])`
  makes a concurrent duplicate wait and then lose.
- The winner creates the Family and the Owner membership in the same transaction
  (`src/modules/family/application/family-management.use-cases.ts:22-44`). A retry with the same name
  returns the same family with `200`. A different name returns `409 REQUEST_ID_CONFLICT`. After the
  caller lost membership, it returns `404` (`family.controller.ts:115-127`).
- The key is scoped to the caller, so another user cannot replay or probe someone else's `requestId`.
  Tests: `test/family.e2e-spec.ts:498, 527, 552`.

---

## Findings

Nothing here is fixed in this PR. Severity is the reviewer's opinion.

### F1. No refresh-token reuse detection (accepted risk)

`rotate` returns `null` for a rotated token and leaves the session active
(`prisma-auth.repository.ts:131-137`). If an attacker steals a refresh token and uses it first, the
real user's next refresh fails with `401`, but the attacker's new token stays valid until that session
is logged out or its 30 days end (`auth.use-cases.ts:13`). The OAuth 2.0 Security Best Current Practice
(RFC 9700, refresh token protection) recommends ending the session when a rotated token is reused.
ADR 0004 chose not to, so a duplicate request cannot sign the user out.
**Severity: medium, accepted.** Say this openly at the defense. A possible middle ground: end the
session only when a rotated token is replayed more than a few seconds after it was rotated.

### F2. Rate limiting (addressed for auth and invites; `refresh` has no policy)

Rate limiting is built (`src/shared/rate-limit.guard.ts`, policies in
`src/shared/rate-limit-policies.ts`, re-checked at `cb0a0b2`): register per IP, login per IP and
per email, invite create per Profile, invite preview and claim per IP and per Profile. Remaining
gaps: `refresh` has no policy, so guessing a refresh token is bounded only by its 256-bit entropy
and the rotation lock (Q1); and the counters are only as strong as the deployment topology, so
confirm the store is shared before scaling past one API instance. **Severity: low remaining (was
high).** The original finding was that nothing throttled requests, so login brute force and
register-based email enumeration were unbounded and each attempt cost one Argon2 hash.

### F3. Login password has no maximum length

`LoginRequestDto.password` accepts any length (`auth.dto.ts:40-43`); only Fastify's 1 MiB body limit
applies. Argon2 pre-hashes long input, so the cost is small, but there is no reason to accept more than
the 128 code points register allows. **Severity: low.** Fix: use the same `{1,128}` bound.

### F4. An open WebSocket survives logout (addressed; re-checked at `cb0a0b2`)

The JWT is checked during the upgrade (`jwt-ws.adapter.ts:30-39`); afterwards the gateway expels
the socket when its session ends or its token expires (`expelWhenTokenExpires` /
`expel(client, "Session ended" | "Token expired")` in
`src/modules/realtime/presentation/hints.gateway.ts`). Membership loss evicts the Profile from
Family rooms: `RealtimeEvictionPort.evictFromFamily` is called by the family cleanup worker after
the revocation commits. The hub also re-checks access at each delivery and fails closed, so a hint
is not delivered to a socket whose membership check fails; hints carry IDs only and the follow-up
REST call is checked, so any residual leak is limited to "something changed". **Severity: low,
addressed.**

### F5. `JWT_SECRET` has no minimum strength check

`requireEnv("JWT_SECRET")` only checks that the value is not empty (`src/modules/auth/auth.module.ts:33-35`,
`src/infrastructure/config/require-env.ts`). An HS256 secret that is short can be brute-forced offline
from any issued JWT. **Severity: medium for production.** Fix: refuse to start when the secret is shorter
than 32 bytes, and generate it with `openssl rand -base64 48` in the deploy notes (`W2-N6`).

### F6. `FamilyAccessPolicy.requireAccessible` trusts the caller to scope the query

`requireAccessible` accepts any `Promise<T | null>` (`family-access.policy.ts:18-23`). A comment says
the query must apply the membership predicate, but nothing enforces it. A new use case that passes an
unscoped `findUnique` would compile and pass unit tests that use a fake. **Severity: low, design risk.**
Already planned mitigations: the route-wide outsider suite (`W2-B5`, `W3-B8`) and the authorization
review (`W4-N2`). Reviewers should check every new `requireAccessible(...)` call.

### F7. Ended sessions and rotated tokens are never deleted

`auth_sessions` and `refresh_tokens` only grow. Every refresh adds a row (`prisma-auth.repository.ts:147-149`)
and nothing deletes expired sessions. Harmless at demo scale. **Severity: low.** Fix: add them to the
retention job (`W3-N3`). Deleting an expired `auth_sessions` row cascades to its tokens
(`prisma/schema.prisma:52`, `onDelete: Cascade`).

### Re-checked since the first pass

Invite claim, preview and revocation, leave and transfer ownership, dissolve, and remove member
with revocation of shares and conversations are on `main` and were re-checked at `cb0a0b2`
(12 Dec 2026): claim (Q4), rate limiting (F2) and socket eviction (F4). AGENTS.md lists these as
code that needs a line-by-line second reader; the reviewers of those PRs were the second readers,
and this refresh only updates the status claims above.
