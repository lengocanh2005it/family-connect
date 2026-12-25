# Cross-review: Android offline and sync (W4-T3)

Reviewer: Tuấn Anh. Code author: Huy. Refs #59.

Scope: Android outbox, cache and offline location stops (issues #38–#41). Read on `main` at `ca71207`. Android paths are relative to `app/app/src/main/java/com/familyconnect/app/`. Android tests are under `app/app/src/test/java/com/familyconnect/app/`.

## Defense questions

### Q1. Where does an offline message live, and what happens if the process dies halfway through sending it?

- `RoomMessageOutbox.enqueue` in `core/outbox/MessageOutbox.kt` stores the payload and owner before attempting delivery. `OutboxEntity` in `core/outbox/OutboxStore.kt` uses the message's `clientMessageId` as the `idempotencyKey` primary key in Room's `sync_outbox` table.
- A process kill can leave a row in `SENDING`. On the next `flush`, `requeueStuck` returns claims older than 60 seconds to `QUEUED` with the same key. The cutoff is checked during a flush, so it gives no guarantee of delivery within a minute.
- Test: `core/outbox/RoomMessageOutboxTest.kt` (`anAttemptCutOffByProcessDeathIsRequeued`) simulates the interrupted attempt with a fake DAO. It exercises recovery logic without force-stopping Android.

### Q2. When connectivity returns, which operation goes first and when does automatic retry stop?

- `WorkManagerOutboxScheduler.schedule` in `core/outbox/OutboxWorker.kt` appends unique work named `sync_outbox` with a connected-network constraint. `OutboxWorker.doWork` returns `Result.retry()` when `flush` returns false, with exponential backoff starting at 15 seconds.
- `RoomMessageOutbox.flush` takes the oldest queued rows first within each group. Check-ins go ahead of chat and can wait for retry without blocking the accompanying Arrived message. A chat message that returns `Queued` ends that pass.
- In `RoomMessageOutbox.attempt`, a retryable chat failure returns the row to `QUEUED` until attempt eight, when it becomes `FAILED`. An upgrade-required response fails immediately. A user can explicitly requeue a failed entry through `deliver`.
- Test: `core/outbox/RoomMessageOutboxTest.kt` (`aRejectedMessageLeavesTheOutboxInsteadOfRetrying`, `aPhotoIsQueuedWithItsMediaIdAndRetriedWithoutUploadingAgain`).

### Q3. The server saved the message but the response was lost. Why does the retry produce only one message?

- `RoomMessageOutbox.attempt` passes the stored `item.idempotencyKey` to `chat.send` on every attempt. The local claim coordinates workers on one device. The server must still recognize the repeated request because the device may never have recorded `SENT`.
- The same distinction applies to a Moment. `RoomMomentOutbox.deliver` in `core/outbox/MomentOutbox.kt` saves each uploaded media ID with `dao.updatePayload` before creating the post. A retry can reuse those saved IDs and the original request ID.
- Tests: `api/test/chat.e2e-spec.ts` checks sequential and racing duplicates (T13). `api/test/idempotency.e2e-spec.ts` checks that one Moment is stored when the same `requestId` races.

### Q4. A member is removed while offline. What happens to their cached history and unsent messages?

- The phone can still display previously downloaded data until it learns of the removal. `api/test/sync-messages.e2e-spec.ts` checks that even a valid cursor gets `404` after removal.
- `api/family/FamilyRepository.kt` calls `purgeFamily` for removed Families. `core/cache/CachePurger.kt` then deletes that Family's outbox, drafts and cache and removes the associated local Moment photos. A chat send that gets `404` for a resolved conversation takes the narrower `dao.deleteConversation` path in `RoomMessageOutbox.attempt`. A photo send drops just that row.
- On sign-out, `purgeAll` cancels outbox work, collects photo paths, clears all Room tables and deletes the files. `RoomMessageOutbox.attempt` also checks the session and uses `policy.writeIfCurrent` to guard writes against a stale cache epoch.
- Test: `core/outbox/RoomMessageOutboxTest.kt` (`aFamilyWhoseGroupChatIsNotFoundHasItsWholeOutboxCleared`).

### Q5. If the user stops sharing offline, what can the app guarantee before the server confirms the stop?

- `LocationSharingController.stopSharing` in `core/location/LocationSharingController.kt` can leave an active share marked `stopPending`. The controller excludes that share from publishing and retries the stop. Until the server receives it or the share expires, the server can still expose the last accepted sample.
- For stop-all, `core/location/ActiveShareStore.kt` persists the pending command by user through `writePendingStopAll`. The controller restores it with `readPendingStopAll`, blocks new sharing and reuses the command ID on retry.
- Tests: `core/location/LocationSharingControllerTest.kt` (`stopNetworkErrorStaysActiveAndCanRetry`, `stopAllPersistsAcrossRestartBlocksNewSharingAndReusesCommandId`).

## Findings

Nothing here is fixed in this review. Severity is the reviewer's opinion.

- **F1. A process kill between a successful upload and `dao.updatePayload` can cause a second upload.** Low: `RoomMomentOutbox.deliver` has no saved media ID for that photo on restart. The post's request ID protects creation of the Moment, but the first upload can remain unattached.
- **F2. A process kill after `clearAllTables` can leave local photos behind.** Medium: `CachePurger.kt` holds the paths in memory until `queuedPhotos.forEach(photos::delete)`. A subsequent purge cannot recover those paths from the cleared rows. The same window exists after a Family purge.
