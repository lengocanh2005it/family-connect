# Route authorization: every route against every role

W4-N2 (#58). Four roles are checked:

- **Anonymous:** no token.
- **Outsider:** a signed-in user of another Family.
- **Member:** an active Member of the Family.
- **Owner:** the Family Owner.

`api/test/route-security.e2e-spec.ts` is the executable copy of this table. It fails when a route is mounted and missing here, when a row names a route that no longer exists, when a protected route answers anything but `401` without a token, when a versioned route is not under `/v1`, and when a Family route lets in another Family's user or a Member who left. Run it with `bun run test:e2e -- route-security`.

## Routes for no Family (the caller's own data)

These are `exempt` in the suite: each acts only on the caller, whose id comes from the JWT. The codes below were measured on the e2e database (17/12/2026); isolation between two Profiles is tested by the named suites.

| Route | Anonymous | Outsider | Member | Owner | Why it is safe |
| --- | --- | --- | --- | --- | --- |
| `POST /v1/auth/register` | 201 | 201 | 201 | 201 | Public; creates the caller only (rate limited). |
| `POST /v1/auth/login` | 200 | 200 | 200 | 200 | Public; returns the caller's tokens (rate limited). |
| `POST /v1/auth/refresh` | 401 | 401 | 401 | 401 | The refresh token in the body names the session, never a user id; checked in `auth.e2e-spec.ts`. |
| `POST /v1/auth/logout` | 204 | 204 | 204 | 204 | Ends only the session of the given refresh token, also when retried; checked in `auth.e2e-spec.ts`. |
| `GET /v1/me` | 401 | 200 | 200 | 200 | The caller's own Profile, id from the JWT (`auth.e2e-spec.ts`). |
| `PATCH /v1/me` | 401 | 200 | 200 | 200 | Changes only the caller, even if the body names another Profile (`auth.e2e-spec.ts`). |
| `PUT /v1/me/avatar` | 401 | 400 | 400 | 400 | Changes only the caller's picture, id from the JWT; the probe sends no file (`avatar.e2e-spec.ts`). |
| `DELETE /v1/me/avatar` | 401 | 204 | 204 | 204 | Removes only the caller's picture (`avatar.e2e-spec.ts`). |
| `GET /v1/me/privacy` | 401 | 200 | 200 | 200 | Own settings (`privacy.e2e-spec.ts`). |
| `POST /v1/me/sharing/stop-all` | 401 | 204 | 204 | 204 | Stops only the caller's shares (`privacy.e2e-spec.ts`). |
| `POST /v1/me/deletion-requests` | 401 | 200 | 200 | 200 | Records a deletion request for the caller only; nothing is deleted by the route (`privacy.e2e-spec.ts`). |
| `POST /v1/families` | 401 | 409 | 409 | 409 | Creates a Family owned by the caller; `409 ALREADY_IN_FAMILY` because the probe Profiles already have one (`family.e2e-spec.ts`). |
| `GET /v1/families` | 401 | 200 | 200 | 200 | Lists only the caller's Families (`family.e2e-spec.ts`). |
| `POST /v1/invites/claim` | 401 | 400 | 400 | 400 | Joins by a secret invite token; the probe token is invalid, so everyone gets the same `400` (`family.e2e-spec.ts`). |
| `POST /v1/invites/preview` | 401 | 400 | 400 | 400 | Same, read-only (`invite-preview.e2e-spec.ts`). |
| `GET /v1/notifications` | 401 | 200 | 200 | 200 | The caller's own inbox (`notifications.e2e-spec.ts`). |
| `GET /v1/notifications/changes` | 401 | 200 | 200 | 200 | The caller's own inbox (`sync-notifications.e2e-spec.ts`). |
| `GET /v1/notifications/unread-count` | 401 | 200 | 200 | 200 | Counts the caller's own rows. |
| `POST /v1/notifications/read-all` | 401 | 204 | 204 | 204 | Marks only the caller's rows. |

Public pages: `GET /health` (200), `GET /join` (200) and `GET /.well-known/assetlinks.json` (200) serve no user data.

## Routes for a Family resource

Every row is in the suite's `ROUTES` table. The suite checks, for each one: the control caller is not refused; a user of another Family gets `404`; the same caller gets `404` after leaving the Family; and a random id gets the same `404`. `leaverAllowed` rows still serve a Member who left (history of an archived DM). `actor: owner` rows use the Owner as the control, for routes valid only for the Owner, the author or the share owner.

| Route | Control caller | What protects it |
| --- | --- | --- |
| `GET /v1/families/:id` | Member | Active membership. |
| `GET /v1/families/:id/members` | Member | Active membership. |
| `PUT /v1/families/:id/members/me/status` | Member | Caller's own status. |
| `DELETE /v1/families/:id/members/me/status` | Member | Caller's own status. |
| `GET /v1/families/:id/members/changes` | Member | Active membership. |
| `POST /v1/families/:id/invites` | Member | Active membership (Owner rule checked in family specs). |
| `GET /v1/families/:id/invites` | Member | Active membership. |
| `POST /v1/families/:id/invites/:inviteId/revoke` | Member | Active membership. |
| `GET /v1/families/:id/locations` | Member | Active membership; recipient rules in the location specs. |
| `POST /v1/families/:id/places` | Member | Active membership. |
| `GET /v1/families/:id/places` | Member | Active membership; PRIVATE places stay with their creator. |
| `GET /v1/families/:id/places/:placeId` | Member | Active membership. |
| `PATCH /v1/families/:id/places/:placeId` | Member | Active membership. |
| `DELETE /v1/families/:id/places/:placeId` | Member | Active membership. |
| `POST /v1/families/:id/checkins` | Member | Active membership. |
| `GET /v1/families/:id/checkins` | Member | Active membership. |
| `POST /v1/families/:id/leave` | Member | Membership ends by the call itself. |
| `POST /v1/families/:id/dissolve` | Owner | Owner only. |
| `DELETE /v1/families/:id/members/:userId` | Owner | Owner only. |
| `POST /v1/shares` | Member | Active membership; the owner is the caller. |
| `PATCH /v1/shares/:id` | Owner | Share owner. |
| `PUT /v1/shares/:id/location` | Owner | Share owner. |
| `POST /v1/shares/:id/stop` | Owner | Share owner. |
| `GET /v1/families/:id/conversations/group` | Member | Active membership. |
| `POST /v1/families/:id/conversations/direct` | Member | Both Profiles active members. |
| `GET /v1/conversations/:id/messages` | Member | Conversation reader. |
| `GET /v1/conversations/:id/messages/changes` | Member | Conversation reader. |
| `POST /v1/conversations/:id/messages` | Member | Conversation reader; sender from the JWT. |
| `POST /v1/conversations/:id/read` | Member | Conversation reader. |
| `POST /v1/families/:id/media` | Member | Active membership. |
| `GET /v1/media/:id` | Owner | Active membership, then the owner module's rule (Moment: family-wide; chat: conversation readers; unattached: uploader). See ADR 0011. |
| `GET /v1/profiles/:id/avatar` | Member | The Profile itself, or both are active members of the same Family now. |
| `POST /v1/families/:id/moments` | Member | Active membership. |
| `GET /v1/families/:id/moments` | Member | Active membership. |
| `GET /v1/families/:id/moments/changes` | Member | Active membership. |
| `PATCH /v1/moments/:id` | Owner | Author (fixture author is the Owner). |
| `DELETE /v1/moments/:id` | Owner | Author. |
| `POST /v1/moments/:id/comments` | Member | Active membership. |
| `GET /v1/moments/:id/comments` | Member | Active membership. |
| `PUT /v1/moments/:id/reaction` | Member | Active membership. |
| `DELETE /v1/moments/:id/reaction` | Member | Active membership. |
| `PATCH /v1/comments/:id` | Owner | Comment author (fixture author is the Owner). |
| `DELETE /v1/comments/:id` | Owner | Comment author. |
| `POST /v1/notifications/:id/read` | Owner | The notification's recipient (fixture is the Owner's). |

## Can a client name itself?

No request DTO has a user-id field: the sender, author, owner and uploader are always taken from the JWT. The `ValidationPipe` (`whitelist: true`) also strips a forged field when a client sends one. Unit tests pin this for the DTOs that once had one:

- `src/modules/chat/presentation/dto/chat-dto.spec.ts` › strips a forged sender instead of trusting it
- `src/modules/moments/presentation/dto/moments-dto.spec.ts` › validates CreateMomentDto and strips forged authorId
- `src/modules/moments/presentation/dto/reaction-dto.spec.ts` › strips a forged userId
- e2e `test/chat.e2e-spec.ts` › ignores a forged sender and uses the caller from the token
- e2e `test/location-sharing.e2e-spec.ts` › T02/T03 (every share is started with a forged `ownerUserId`)

`POST /v1/families/:id/conversations/direct` takes a `userId`, but it is the *other* member's id, and both must be active members of that Family.

## Gaps

- The `unauthorized` step only proves `401`; it does not prove that every protected route checks the same Auth Session (covered in `auth.e2e-spec.ts`).
- Role-specific behaviour beyond membership (Owner-only rules, author-only edits) has its own tests in each module; this table only proves the outsider/leaver boundary.
