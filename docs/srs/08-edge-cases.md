# 08. Edge Cases: Questions the Instructor May Raise

| Situation | What actually happens | Product answer / how to explain it |
|---|---|---|
| A member **uninstalls the app** | No client remains to emit GPS/chat/presence | The exact cause cannot be detected. The session ends on expiry and updates stop; other members see the old location or "not sharing", with a timestamp |
| The app is **Force Stopped** | Jobs/services may stop | No background operation is promised; server data remains and the session expires by itself; on the next launch the app recovers and reconciles |
| GPS turned off | No new fix | If the app is still running it shows "location unavailable"; viewers only see the status/last timestamp received |
| Location permission revoked | No new valid location can be obtained | Stop collecting and show instructions to grant it again; chat/moments remain usable |
| Internet lost | No new uploads | Allow reading the cache and composing drafts; never show a cached location as live; retry valid commands when the network returns |
| Offline while tapping **Stop Sharing** | The server has not received the revoke | Stop GPS/upload at once on the client; store the revoke to resend; server-side expiry limits the exposure window; remote revoke is not promised while offline |
| A viewer cached the location before the revoke | A local copy may still exist | The app removes the marker after receiving the revoke; it does not promise to delete screenshots or an offline cache that has not synced |
| The user grants only **Approximate** | The location may be coarse | Show the accuracy and an approximate interpretation; never use it to conclude that the user entered a specific place |
| Wrong phone clock | `captured_at` is unreliable | Use the server's `received_at`; reject or flag an implausible timestamp |
| Two location samples arrive out of order | The marker could jump backwards | Use sequence/sampleId/receivedAt and the monotonic contract; update only when the sample qualifies |
| GPS jumps / no fix | The marker is inaccurate | Mark low accuracy, drop clear outliers, never label it "definitely arrived" |
| A member is kicked while offline | The client still holds an old cache | The server rejects every API call from the moment of revocation; when the client reconnects it deletes the family's cache; an earlier offline cache cannot be revoked instantly |
| Real-time events are lost | The UI does not update | On resume/reconnect, fetch a snapshot; do not depend on the subscription alone |
| A message is sent twice | Duplicate | `client_message_id` UNIQUE + transaction / idempotent API |
| The photo uploaded but creating the post failed | Orphan file | Idempotent retry, or cleanup by a job based on file age |
| A post is deleted while someone is reading it | Stale UI | The API returns not-found/no-access; the UI removes the post on refresh |
| Notification permission denied | No OS notification | The in-app Inbox still works; push is not promised |
| SOS sent without a network | Nobody receives it | Show a "not sent" state; never claim the emergency has been handled |
| Geofence delayed / not triggered | No instant event | F23 is a proof of concept only; use Manual Check-in F09 as the stable feature |
| A user posts a photo with EXIF GPS | Coordinates may leak by accident | Review/strip location metadata when preparing the file if needed; the attached-place field must be opt-in |
| Children use the app | Especially sensitive data | No coercive tracking by design; demo with voluntary accounts; compliance is required for a real release |

**Defense message to the instructor:** FamilyConnect only promises **voluntary location sharing that can be stopped**. It does not promise **continuous monitoring that cannot be disabled**. An uninstalled or force-stopped app is an interruption of the data source, not a defect that breaks a child-control function.
