---
status: accepted
---

# Chat photo attachment access

Issue #42 adds PHOTO messages (F18). A PHOTO message stores a media id, not image bytes: the photo is uploaded first to `POST /v1/families/:id/media`, and `messages.media_id` references that sanitized `MediaObject`. The sender may reference only media they uploaded to the conversation's family.

`GET /v1/media/:id` used to serve any media to any active member of the owning family. That is too broad for chat: a photo sent in a DM would be readable by a third family member who learned its id. The read rule is now:

- **Sent in chat:** readable by the readers of a conversation it was sent in. Group chat: an active family member. DM: one of the two participants who has not left. Everyone else gets the same `404` as a random id.
- **Attached to a Moment that is not deleted:** every active family member. (The "not deleted" part was added on 24 Dec 2026; the photo of a deleted Moment follows the next rule.)
- **Attached to nothing:** the uploader only. The 24-hour orphan cleanup removes it otherwise.

The rule lives behind an `AttachmentAccessRegistry` in the media module. Chat implements `AttachmentAccessChecker` as `ChatAttachmentAccess` and registers it when `ChatModule` starts, so media never imports chat and there is no module cycle. Uploader-only for unattached media is what makes this safe: an uploaded photo is not visible to the rest of the family until it is attached to something.

## Considered options

- Leave media family-wide and accept that DM photos are readable by other family members: rejected, it breaks "only the permitted recipients can read the attachment" (F18).
- Put the conversation check inside the media repository: rejected, media would need chat tables or imports, crossing module boundaries.
- Keep `messages.attachment_path` (a storage path) and match it against `media_objects.storage_path`: rejected. A text column has no FK, so cleanup and access checks race with attachment, and the idempotency comparison would compare paths instead of stable ids. `media_id UUID` with a FK to `media_objects` lets orphan cleanup lock and re-check in one place.
- Reject photos in DMs: rejected. The access rule already covers them, and the group/DM difference is not part of F18.

## Consequences

The e2e EXIF test and the route-security media control now download as the uploader, since their fixture media is attached to no Moment. Chat photo access is covered by `api/test/chat-photo.e2e-spec.ts`, including an outsider, a family member outside the DM and a member who left.
