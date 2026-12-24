# Module walkthrough: auth, profile, family, invite and revocation

- **Task:** W4-N1 (issue #59). Owner: Ngọc Anh. Input to the report chapters and the defense Q&A.
- **Specs:** F01–F03 and F22 in [`04-specs-account-family.md`](../srs/04-specs-account-family.md); architecture in [`06-technical-architecture.md`](../srs/06-technical-architecture.md); tests in [`12-test-plan.md`](../srs/12-test-plan.md) (T01, T10, T12, 12.2).
- **Scope:** `api/src/modules/auth/` and the membership, invite and lifecycle part of `api/src/modules/family/`. The profile picture code is in `api/src/modules/moments/`, because it reuses that module's image cleaning and private storage. Paths are under `api/`.

## 1. Purpose and scope

- **Account (F01).** Register, log in, rotate a refresh token, log out, and read or edit your own Profile, including an optional profile picture (#415).
- **Family (F02).** Create a Family (idempotent by `requestId`), list your Families and members, edit your member status, and sync member changes.
- **Invite (F03).** The Owner creates a time-limited invite (a member gets `403`); anyone previews it and claims it to join; it can be listed and revoked.
- **Revocation and privacy (F22).** Leave, transfer ownership, dissolve, remove a member. Every removal revokes shares and closes conversations in the same transaction, and stops realtime delivery.

Out of scope here: rate limiting internals (`shared/`), location and chat content (their own modules), and the Android screens.

## 2. Module boundaries

`auth` and `family` are separate modules. `family` calls `auth` only for the JWT guard; other modules (`location`, `chat`, `realtime`) call `family` through its exported application ports, never its infrastructure.

```mermaid
flowchart LR
  subgraph auth["auth (F01)"]
    AC[AuthController] --> RU[Register / Login / Refresh / Logout]
    OPC[OwnProfileController] --> OP[Get / Update Own Profile]
    RU --> AR[["AuthRepository"]]
    OP --> OPR[["OwnProfileRepository"]]
    PAR[PrismaAuthRepository] -.implements.-> AR
    PAR -.implements.-> OPR
  end
  subgraph family["family (F02, F03, F22)"]
    FC[FamilyController] --> CU[Create / List / Members]
    FC --> LC[Leave / Dissolve / Remove]
    IC[InvitesController] --> CI[Create / Claim / Preview / List / Revoke]
    CU --> FAP[FamilyAccessPolicy]
    LC --> MRP[["MembershipRevocationPort"]]
  end
  MRC[MembershipRevocationCoordinator] -.implements.-> MRP
  MRC --> LR[["LocationShareRepository"]]
  MRC --> CR[["ChatRepository"]]
  FAP --> FR[["FamilyRepository"]]
```

## 3. Auth sessions and tokens

- **Access JWT (15 min):** HS256, carrying `sub` (Profile) and `sid` (Auth Session). The algorithm is pinned on sign and verify, so `alg: none` and algorithm confusion are rejected.
- **Refresh token (30 days):** 32 random bytes in base64url; only its SHA-256 hash is stored. An unsalted hash is safe because the input has 256 bits of entropy.
- **Rotation:** `RefreshUseCase` rotates in one transaction. It locks the `auth_sessions` row (`SELECT ... FOR UPDATE`), re-reads the token under the lock, refuses it when already rotated, the session is ended or it expired, then marks `rotated_at` and inserts the new hash. Two concurrent refreshes therefore give exactly one `200` and one `401`.
- **Every request checks the session, not only the JWT signature:** `VerifyAccessToken` calls `isActive(sessionId, userId, now)` (`ended_at IS NULL` and `expires_at > now`). Logout takes the same lock and sets `ended_at`, so a still-valid JWT stops working at once, over HTTP and on the WebSocket handshake.
- **Passwords:** Argon2id (19 MiB, 2 iterations, parallelism 1). Login verifies against a dummy hash for an unknown email, so it does not leak which emails exist.

### 3.1. Profile picture (#415)

- **Who can read it:** the Profile itself, and anyone who is an `ACTIVE` member of the same Family now. The rule is inside the query (`findPathVisibleTo`). A stranger, a former member, an unknown Profile and a Profile without a picture all give the same `404`. It works both ways after someone leaves.
- **Who can change it:** only the caller. `PUT` and `DELETE /me/avatar` take the Profile from the token, so there is no id to forge.
- **What is stored:** the upload must be JPEG, PNG or WebP. It is decoded and saved again as a 512 px square JPEG without EXIF or GPS, in private storage. Clients get an opaque `avatarVersion`, never the storage path, and the image is sent with `Cache-Control: private, no-store`.
- **Replace and remove:** the Profile row is locked, the path changes and the deletion of the old file is queued in one transaction. Two uploads at once therefore cannot leave a file behind.

## 4. Family, membership and invite

- **Access rule:** `FamilyAccessPolicy.requireAccessible(scopedQuery)` turns `null` into `NotFoundError`. The membership predicate (`user_id = caller`, `status = 'ACTIVE'`) must be inside the query. Outsiders and missing Families get the identical `404`.
- **Create (idempotent):** `requestId` with `@@id([profile_id, request_id])` and `skipDuplicates`. The winner creates the Family and the OWNER membership in one transaction; a retry returns the same Family (`200`), a changed name gets `409 REQUEST_ID_CONFLICT`.
- **Invite:** 80-bit token in Crockford Base32, only its hash stored, TTL 60–3600 s (default 900) from the server clock. Claim runs one transaction under a Family → Profile → Invite lock order and marks it used together with the membership insert; a second Profile gets `409 INVITE_ALREADY_USED`, and the original claimant's retry returns the Family.
- **One active membership:** a Profile has at most one ACTIVE membership (a partial unique index and `409 ALREADY_IN_FAMILY`), and a rejoining Profile reactivates its INACTIVE row as MEMBER.
- **Lifecycle:** leave (with Owner transfer), dissolve, remove. Each runs under the Family lock and calls `MembershipRevocationPort.revoke(tx, …)` in the same transaction: active shares are stopped, the Profile is removed from share recipients, and conversation memberships get `left_at`. `reactivate` restores only the group membership on rejoin.
- **Realtime:** after the transaction commits, the cleanup worker evicts the Profile from the Family and conversation rooms, so sockets do not keep receiving hints for a Family they left.

## 5. Key decisions

- Session-backed JWTs (ADR [0004](../adr/0004-end-auth-session-on-logout.md)): logout ends the session instead of waiting for the JWT to expire.
- One active Family per Profile (ADR [0007](../adr/0007-one-active-family-membership-per-profile.md)).
- Invites survive a retry by their claimant (ADR [0006](../adr/0006-keep-used-family-invites-for-retries.md)).
- Cross-module revocation through an application port, coordinated on the caller's transaction, so nothing is revoked halfway.

## 6. Tests

- `test/auth.e2e-spec.ts`: refresh rotation race (`[200, 401]`), logout that races a refresh, minimum version only on register and login, own Profile isolation, forged profile id in `PATCH /me`.
- `test/family.e2e-spec.ts`: invite claim replay, concurrent claim, rejoin reactivation, concurrent Family creation, outsider vs missing Family `404`, deactivated membership refused with the same JWT.
- `test/family-lifecycle.e2e-spec.ts`: leave/remove revokes shares, recipients and conversations; concurrent removes; replay after dissolution.
- `test/avatar.e2e-spec.ts`: clean square picture, `404` for an outsider and in both directions after leaving, old file queued for deletion, non-image refused.
- `test/security-checklist.e2e-spec.ts` and `test/route-security.e2e-spec.ts`: Section 12.2 mapping and the outsider/leaver boundary of every route.
- Unit: `src/modules/auth/application/*.spec.ts`, `src/modules/family/application/*.spec.ts` (access policy, lifecycle, invite claim, membership conflict).

## 7. Limits

- No refresh-token reuse detection: a replayed rotated token gets `401` but does not end the session (ADR 0004 trade-off).
- `refresh` has no rate-limit policy; the 256-bit token entropy and the rotation lock bound guessing.
- Register reveals that an email already exists (`409 EMAIL_ALREADY_EXISTS`), by product choice; login does not.
- Ended sessions and rotated tokens are never deleted yet (retention job gap).
- `JWT_SECRET` strength is the deploy's responsibility.
- Uploading a profile picture has no rate limit. A second person has not yet read the picture access rule line by line (open on 24 Dec 2026).

## 8. Open questions from the walkthrough

Written from the code on `main` on 17 Dec 2026. The defense questions for this module are in [`../defense/auth-invite-revocation-questions.md`](../defense/auth-invite-revocation-questions.md) (W4-B3, cross-reviewed by Văn Bảo).
