# Cross-review: media storage and location (W4-N3)

Reviewer: Ngọc Anh. Code author: Tuấn Anh. Refs #59.

Scope: `api/src/modules/moments/` (media upload, download, sanitizing, storage, orphan cleanup) and `api/src/modules/location/` (shares, samples, freshness, places, check-ins, privacy). Read on `main` on 17 Dec 2026, after #354 changed the media read rule (ADR [0011](../adr/0011-chat-photo-attachment-access.md)).

## Defense questions

### Q1. A user uploads a photo. What happens to it, and can a stranger read it?

- `UploadMediaUseCase` first requires an active membership of that Family, then caps the size (10 MB), sniffs the real format from the bytes (JPEG, PNG, WebP), and re-encodes with `SharpImageSanitizer`, which strips EXIF, GPS, XMP and IPTC. Only the sanitized bytes are written, under a random name on a private volume (or a private Azure container), and a `MediaObject` row records Family, uploader, path, MIME and size.
- `GET /v1/media/:id` requires an active Family member, then applies the owner module's rule: Moment media is readable by the whole Family, a chat photo only by the readers of a conversation it was sent in, and unattached media only by its uploader. Everyone else gets the same `404` as a random id.
- The response sends `X-Content-Type-Options: nosniff` and `Cache-Control: private, no-store`; there is no public URL.
- Tests: `test/moments.e2e-spec.ts` (EXIF/GPS stripped, outsider and revoked member `404`), `test/chat-photo.e2e-spec.ts` (DM photo hidden from another member).

### Q2. How does orphan media cleanup avoid deleting a photo that is still being attached?

- A media object is an orphan when it is older than 24 hours, has no `moment_media` row and no `messages.media_id` pointing at it. The worker locks the candidate rows (`FOR UPDATE`), re-checks both references under the lock, deletes the row and enqueues a `MEDIA_DELETE` cleanup task in the same transaction.
- An attachment that committed before the lock is seen by the re-check; one attempted after the lock waits, then fails on the FK (`ON DELETE RESTRICT`) instead of being silently cascaded away.
- Test: `test/retention.integration-spec.ts` (chat-only media survives) and `src/modules/moments/infrastructure/orphan-media-cleanup.worker.spec.ts`.

### Q3. How is location freshness decided, and why can an old sample never look new?

- Freshness is computed only from the server's `received_at`: `FRESH` within 2 minutes, otherwise `STALE`, with `UNKNOWN`, `SHARING_OFF` and `ACCURACY_LOW` for the other cases (`domain/location-freshness.ts`). The client's `captured_at` is checked for plausibility only; a phone with a wrong clock cannot fake freshness.
- A monotonic `seq` guard rejects an older update overwriting a newer one, and each sample is unique by `(share_id, client_sample_id)`.
- Tests: `location-sharing.e2e-spec.ts`, `location-freshness` unit tests, `test/family-locations-membership.e2e-spec.ts`.

### Q4. Who can read a location share? What happens when a member is removed?

- `GET /v1/families/:id/locations` returns only shares visible to the Family or naming the caller as a recipient; the repository applies that predicate, not the UI.
- Removal revokes in one transaction: active shares are stopped, the Profile leaves the recipient lists, and conversations get `left_at` (`MembershipRevocationCoordinator`). The realtime hub also re-checks access on each delivery and evicts the rooms after commit.
- Tests: `test/location-sharing.e2e-spec.ts` (revoked member `404` with the old JWT and share id, recipient removed by PATCH), `test/family-lifecycle.e2e-spec.ts`.

### Q5. What stops a client from forging who owns a share or where it came from?

- The owner is always the caller from the JWT; a forged `ownerUserId` in the body is stripped by the validation whitelist.
- Coordinates must be in range, `capturedAt` must be plausible, and the share must be ACTIVE and unexpired for the caller to publish.
- Tests: `test/location-sharing.e2e-spec.ts` (T02/T03 start every share with a forged `ownerUserId`), `test/chat.e2e-spec.ts` (forged sender).

## Findings

Nothing here is fixed in this review. Severity is the reviewer's opinion.

- **F1. Unattached media is uploader-only, which also hides a just-uploaded Moment photo from the rest of the Family until the Moment is created.** Low: the app uploads and posts in one flow, and only the uploader needs to read it in between.
- **F2. `GetMediaStreamUseCase` depends on the `AttachmentAccessRegistry`; a module that attaches media but never registers a checker makes its media uploader-only.** Low, fail-closed by design: `ChatModule` registers in its constructor, and a new module must do the same.
- **F3. Orphan cleanup can delete a chat photo that stayed queued for over 24 hours.** Medium: the outbox then retries a send whose media is gone (`404`); the app keeps the rest of the conversation (see the outbox handling), but the photo is lost. A longer grace period or reserving media for queued messages would fix it.
