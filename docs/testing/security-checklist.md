# Security checklist → tests

Every line of [Section 12.2](../srs/12-test-plan.md#122-security-tests) maps to the
tests that prove it. `SEC-NN` is the line's position in Section 12.2 (the first
bullet is `SEC-01`). `api/test/security-checklist-doc.e2e-spec.ts` fails when a
Section 12.2 line has no row here, when a row's first words no longer match its
line, or when a test file named here does not exist. So: add, remove or reorder
a line in Section 12.2, and update this table in the same PR.

Test files are under `api/`. "e2e" means `bun run test:e2e`, "unit" means
`bun run test`, "integration" means `bun run test:integration`.

Status: `covered` (all of the line is proven), `added in #NNN` (proven by a
test that PR added), `partial` (what exists is proven, the rest waits for the
named issue), `pending` (the feature is not built yet).

| ID | Section 12.2 line (first words) | Tests (file › test) | Status |
| --- | --- | --- | --- |
| SEC-01 | Auth use-case unit tests use in-memory fakes and a controlled clock … | unit `src/modules/auth/application/auth.use-cases.spec.ts` (fakes + fixed clock); unit `src/modules/auth/application/own-profile.use-cases.spec.ts`; e2e `test/auth-openapi.e2e-spec.ts` › all (Swagger from the mounted Auth controllers) | covered |
| SEC-02 | On real PostgreSQL, concurrent refreshes with the same token … | e2e `test/auth.e2e-spec.ts` › rotates once after the access JWT expires and leaves the replacement valid | covered |
| SEC-03 | Logout with a rotated token ends its session … | e2e `test/auth.e2e-spec.ts` › ends the matching session via a rotated token even when logout races a refresh (HTTP + WebSocket handshake, separate session keeps working); e2e `test/realtime-rooms.e2e-spec.ts` › refuses the upgrade when the Auth Session has ended; › closes the socket with 4001 when its Auth Session is logged out | covered |
| SEC-04 | With `MIN_SUPPORTED_APP_VERSION` enabled, register and login enforce it … | e2e `test/auth.e2e-spec.ts` › enforces minimum versions only on register and login and validates refresh bodies | covered |
| SEC-05 | With two Profiles signed in on real PostgreSQL … | e2e `test/auth.e2e-spec.ts` › Own Profile API › reads and updates only the caller even if PATCH names another Profile; › rejects invalid names and missing, invalid or ended sessions; › publishes the mounted security, request and response schemas in Swagger | covered |
| SEC-06 | A Member of group A cannot query group B's moments, location_samples or messages … | e2e `test/route-security.e2e-spec.ts` › every Family route (locations, shares, conversations, messages) › hides Family A from a user of Family B; e2e `test/chat.e2e-spec.ts` › hides every chat route from a user of another family; e2e `test/chat-direct.e2e-spec.ts` › hides DMs from a user of another family; e2e `test/family.e2e-spec.ts` › withholds location fields after the share expires and refuses outsider reads; e2e `test/realtime-rooms.e2e-spec.ts` › does not deliver a family hint to an outsider or an inactive member | partial: moments need #34 (add their routes to `ROUTES`) |
| SEC-07 | A Member cannot forge the `sender_id` or the `owner_user_id` of a location share … | e2e `test/chat.e2e-spec.ts` › ignores a forged sender and uses the caller from the token; e2e `test/security-checklist.e2e-spec.ts` › SEC-07 › starts the share for the caller even if the body names another owner; › refuses a sample sent to another Member's share | added in this PR (owner_user_id); sender_id covered |
| SEC-08 | A different Profile receives `409 INVITE_ALREADY_USED` when claiming a used token … | e2e `test/family.e2e-spec.ts` › joins with a Family Invite Token and returns the same Family on retry (another Member gets 409); › lets only one Profile join when they claim the same Family Invite concurrently; › returns 410 when an unused Family Invite expires while a concurrent membership wins; › returns 404 to a Profile outside the Family with an unknown Family Invite Token | covered |
| SEC-09 | The original claimant with an active … | e2e `test/family.e2e-spec.ts` › joins with a Family Invite Token and returns the same Family on retry (200 with the current Family) | partial: retry after expiry and the one-membership roster check have no test yet |
| SEC-10 | A revoked member cannot read new locations through the endpoint … | e2e `test/security-checklist.e2e-spec.ts` › SEC-10 › hides the family's locations once the membership is revoked, share id or not; `it.failing` › ends a revoked member's share so the family stops seeing it (known gap); e2e `test/realtime-rooms.e2e-spec.ts` › stops delivering a family's hints to every socket of an evicted member | added in this PR; partial: the revocation flow needs #30 (W2-N5) |
| SEC-11 | Private media storage: photos cannot be accessed … | none: media storage is not built | pending: needs #32 |
| SEC-12 | Retrying with the same `client_message_id`, `client_sample_id` or `requestId` … | e2e `test/chat.e2e-spec.ts` › stores one message for the same clientMessageId sent twice (T13); › stores one row when duplicates race; integration `test/chat-schema.integration-spec.ts` › stores one message per sender and clientMessageId; e2e `test/family.e2e-spec.ts` › stores one sample under concurrent uploads with same client ID; › creates one Family and one active Owner for concurrent requests | covered (full audit: #55) |
| SEC-13 | W1-N6 on real PostgreSQL: two concurrent creates … | e2e `test/family.e2e-spec.ts` › creates one Family and one active Owner for concurrent requests; › scopes retry keys to the original Profile and rejects a changed name; › replays after transfer and refuses after access loss or dissolution | covered |
| SEC-14 | W1-N6 reads include only active memberships. The member list returns identical `404` … | e2e `test/family.e2e-spec.ts` › lists only the caller's active Family memberships, newest first; › lists only active members and refuses outsiders or revoked memberships; › uses the current membership status with the same JWT; › returns the same not-found response for an outsider and a missing family; › publishes the three operation contracts in Swagger | covered |
| SEC-15 | W2-N3 Android ViewModel tests cover retrying … | unit (Android) `app/app/src/test/java/com/familyconnect/app/ui/family/creategroup/CreateGroupViewModelTest.kt` › timeoutAndRecreationKeepTheOriginalRequest; › explicitlyStartingAgainUsesANewRequestId; unit (Android) `app/app/src/test/java/com/familyconnect/app/ui/family/FamilyDirectoryViewModelTest.kt` › refreshClearsMembersWhenTheOpenFamilyBecomesUnavailable | partial: invite targeting, scan/manual join and claim retry have no ViewModel test yet |
| SEC-16 | Backward compatibility: `oasdiff breaking` against the previous release spec … | CI `.github/workflows/api-contract.yml` (oasdiff against the PR base, #118); `scripts/release-check.sh` (against the previous release, see below) | partial: golden requests and Kotlin DTO decoding have no test or issue yet |
| SEC-17 | An app build below `MIN_SUPPORTED_APP_VERSION` receives `426` … | e2e `test/app-version.e2e-spec.ts` › rejects an old Android build with 426 APP_UPDATE_REQUIRED; e2e `test/auth-openapi.e2e-spec.ts` › shows the shared error envelope for register 426 | partial: "cached data stays readable" is Android, needs #54 |

## Proving the new tests can fail

Each test added for this table was run once against code with the rule removed,
and went red; the code was then restored.

| Test | Rule removed | Result |
| --- | --- | --- |
| SEC-07 › starts the share for the caller even if the body names another owner | `POST /v1/shares` took the owner from `body.ownerUserId` | red |
| SEC-07 › refuses a sample sent to another Member's share | `PublishLocationUseCase` dropped `ownerUserId !== callerId` | red |
| SEC-10 › hides the family's locations once the membership is revoked | `GetFamilyLocationsUseCase` skipped `getFamilyForActiveMember` | red |

## Release day (W4-B4)

Run the compatibility check and the security suites against the previous
release, from `api/`:

```sh
export DATABASE_URL=postgresql://family:family@localhost:5432/<a disposable db>
./node_modules/.bin/prisma migrate deploy
bun run release:check v0.9.0          # a git tag or ref of the previous release
bun run release:check ./prev-openapi.json   # or that release's spec file
```

It needs `oasdiff` on `PATH` (`brew install oasdiff`) and a database it may wipe.
The script:

1. exports the current spec with `scripts/export-openapi.ts`,
2. exports the previous release's spec from the given ref (with the same
   exporter, as CI does) or takes the given file,
3. runs `oasdiff breaking --match-path '^/v1/' --fail-on ERR`,
4. runs the e2e suites listed in this table,
5. prints a PASS/FAIL summary and exits non-zero if any step failed.

Attach the summary to the release PR. Rows still `pending` or `partial` on
release day go into the release notes as known gaps.
