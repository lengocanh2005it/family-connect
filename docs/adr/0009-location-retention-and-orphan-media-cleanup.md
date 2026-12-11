---
status: accepted
---

# Location retention and orphan media cleanup

Issue #51 adds two scheduled jobs: location retention and orphan media cleanup. Both run in-process like `FamilyCleanupWorker` (timer + `Clock`, switchable off via `LOCATION_RETENTION_WORKER=off` and `ORPHAN_MEDIA_CLEANUP_WORKER=off`), each batch capped at 500 records per tick, and each owned by its own module — `LocationRetentionWorker` in location, `OrphanMediaCleanupWorker` in moments. See [issue #51](https://github.com/lengocanh2005it/family-connect/issues/51).

For location, the job materializes expiry (`ACTIVE` → `EXPIRED` when `expiresAt <= now`) and deletes `LocationSample` rows older than 24 hours (`receivedAt < now - 24h`), regardless of share state. A sample received exactly 24 hours ago is retained until it becomes older than 24 hours. `LocationShare` rows are never hard-deleted by this job: the row is a tombstone carrying the unique `commandId`, so a delayed retry of `POST /shares` returns the original session (state `EXPIRED`) instead of creating a new share. Tombstones live until Profile or Family deletion cascades, following the lifetime approach of ADR 0005, ADR 0006, and ADR 0008.

For media, an **Orphan Media Object** is one whose `createdAt` is older than 24 hours with no `moment_media` row and whose `storagePath` is not referenced by any `messages.attachment_path`. Media attached to a soft-deleted Moment still has a `moment_media` row and is preserved. Cleanup first locks the media rows (`FOR UPDATE`), then re-checks the Moment/chat references after the lock is held, deletes the `MediaObject` row, and enqueues a `FamilyCleanupTask(MEDIA_DELETE)` with dedup key `media:orphan:<mediaId>` in the same transaction; the existing cleanup worker retries blob deletion with backoff. Upload has no idempotency key, so the 24-hour window is what protects offline drafts and retries. Locking before the reference re-check serializes cleanup with attachment: an attachment committed before the lock is seen by the post-lock re-check, while an attachment attempted after the lock waits and then fails on the FK if the media was deleted, instead of being silently removed by cascade.

## Considered options

- Hard-delete expired `LocationShare` rows: rejected. The cascade would also delete samples and recipients, and a retry with the same `commandId` would then create a second share with a fresh expiry, breaking idempotency.
- Derive `EXPIRED` from `expiresAt` without writing it: rejected. Materializing expiry gives the retention job a simple predicate (`state = ACTIVE AND expiresAt <= now`) and leaves a durable record that the session ended by time rather than by revocation.
- Delete the blob inline in the orphan job: rejected. A `MEDIA_DELETE` task reuses the existing retry/backoff instead of inventing a second retry loop.
- Recheck eligibility without locking the media row: rejected. A concurrent attach could commit after the re-check and then be removed by the `ON DELETE CASCADE` from `moment_media` to `media_objects`, silently deleting user data. Cleanup therefore locks the media rows during its re-check; `CreateMoment` itself remains unchanged.

## Consequences

`LocationShare` tombstone rows accumulate for the lifetime of the Profile or Family. They carry no coordinates, recipients beyond the recorded audience, and timestamps only, so growth is slow.

The chat guard on orphan cleanup is currently a no-op in practice: no `PHOTO` message exists yet (F18 / issue #42), but the anti-join on `messages.attachment_path` is required by section 7.5 of the database design and keeps the job safe once photo messages ship.

Soft-deleted Moments keep their media forever. Hard-deleting a Moment's media after soft-delete is out of scope for issue #51.
