# Family Connect

Family Connect coordinates consent-based sharing between family members.

Single context. See `docs/adr/` for architectural decisions.

## Language

**Profile**:
A person's identity and account information in Family Connect.
_Avoid_: user, account, person

**Auth Session**:
An independent period of signed-in access for a Profile. It starts at sign-in and ends when it expires or the Profile signs out of that session.

**Family**:
A group of profiles that share information only under explicit membership and access rules.
_Avoid_: group, household

**Family Member**:
A profile accepted into a family under a defined role and membership status.
_Avoid_: user, account, participant

**Family Owner**:
A family member with the OWNER role.
_Avoid_: admin, creator

**Family Membership**:
The authoritative relationship between a profile and a family. An active membership grants access as a family member within the scope of that role, and an inactive membership grants no such access.
_Avoid_: access, permission, linkage

A Profile may have at most one active Family Membership at a time. Inactive memberships preserve membership history and do not grant access. After a membership becomes inactive, the Profile may create or join a Family, including rejoining the Family whose membership became inactive.

Rejoining through a Family Invite creates or reactivates membership with the `MEMBER` role.

**Family Invite**:
A time-limited, single-use offer issued by a **Family Owner** that lets a **Profile** join a **Family**.
_Avoid_: invite, invitation

**Family Invite Token**:
The secret credential attached to a Family Invite and presented when accepting it.
_Avoid_: code, QR

**Family Invite Link**:
A shareable way for a Family Owner to offer a Family Invite to a Profile who is not present.
_Avoid_: join link, invitation link

**Family Invite Preview**:
The Family and inviting Family Member shown to a Profile with a Family Invite Token before the Profile decides to accept the Family Invite.
_Avoid_: invite details, invite info

**Outstanding Family Invite**:
A Family Invite that a Profile can still accept: it has not been used, revoked, or expired.
_Avoid_: active invite, pending invite

## ShareSession

A time-limited, revocable commitment by a **Profile** to share their location with selected recipients (or the whole **Family**). Its lifetime is independent of the Profile's **Auth Sessions**.

A session is **active** iff:
- it has not been revoked (`revokedAt === null`), AND
- the current server time is strictly before `expiresAt` (`now < expiresAt`).

## LocationFreshness

The trustworthiness indicator computed **on the server** from the latest accepted `LocationSample`. Freshness is always derived from `received_at` (server clock); `captured_at` (client clock) is used only for plausibility.

| Status | Condition |
|---|---|
| `FRESH` | Active session **and** `received_at` ≤ 2 minutes ago |
| `STALE` | Active session **and** `received_at` > 2 minutes ago |
| `UNKNOWN` | Active session, but no sample yet or `captured_at` is implausible |
| `SHARING_OFF` | Session is expired or revoked |

`ACCURACY_LOW` is a **flag** (not a status). It is set alongside any status when `accuracyMeters > 100`. It never overrides the status.

## LocationSample

A single GPS reading sent by the sharer's device. Contains:
- `capturedAt` – client-reported time of the fix (reference only)
- `receivedAt` – server-clock timestamp when the API accepted the sample (authoritative)
- `accuracyMeters` – horizontal accuracy radius in metres as reported by the device OS

## Observation

A location fix read on the sharer's device. It may never be sent: only an Observation the device sends becomes a **LocationSample**.

## Movement State

The sharer's device's own estimate of whether the sharer is `STATIONARY`, `MOVING` or `UNKNOWN`, meaning there is not enough current evidence to say. It is not **LocationFreshness**: the two `UNKNOWN` values are unrelated.

## FreshnessWindow

The 2-minute threshold that separates `FRESH` from `STALE` (Section 6.4). The **Adaptive Update Interval** and the longest wait of an **Event-Triggered Update** are capped at 90 seconds, leaving 30 seconds of margin before an accepted sample becomes stale.

## Adaptive Update Interval

The planned time between location sends in an active session. It depends on movement, battery level, and fix accuracy.

## Acquisition Cadence

How often the sharer's device *asks* the phone for an **Observation** during an active session. It depends on **Movement State** and battery level. It is not the **Adaptive Update Interval**, which is about sending, and it is a request: observations may arrive earlier, later or not at all.

## Movement Probe

A short, time-limited request for an **Observation** while location requests are paused, usually because the sharer is not moving. It shows whether they have started to move.

## Event-Triggered Update

A location send made because something significant changed since the **Last Acknowledged Sample** (position, direction or **Movement State**), or because the longest allowed wait has passed. Unlike the **Adaptive Update Interval**, it does not plan the time of the next send.

## Last Acknowledged Sample

The latest **LocationSample** the sharer's device knows the server has accepted. New **Observation**s are compared with it. A send with no confirmed answer does not change it, so it may be older than what the server holds.

## Replay Experiment

An offline comparison of location update policies (fixed interval, **Adaptive Update Interval** or **Event-Triggered Update**) on one synthetic journey. It reports how well a **Location Viewer** would have followed the journey under each policy. It measures tracking quality only: it says nothing about battery use or which policy is better in the field.

## Receiver View

What a **Location Viewer** holds at a given moment: the last delivered **LocationSample**, shown at its reported position until a newer one arrives. Before the first delivery the view is unknown.

## Usable Information

A **Receiver View** is usable when its sample was received within the **FreshnessWindow**. Unknown and older views are not usable.

## ACCURACY_LOW

A flag set when `accuracyMeters > 100`. Shown alongside the freshness status badge; it **never** overrides the freshness status and is not a separate freshness level.

## Place Proximity

Whether a location fix places a Profile within the arrival radius of a place. A fix flagged `ACCURACY_LOW` cannot establish arrival, even when its reported position is at the place.

## Moment

A post shared within a **Family** by an active **Family Member**, containing text (`caption`), attached **MediaObject** items, or both, with optional place and remembered time (`momentAt`). Soft-deleted via `deletedAt` and visible only to active members of that **Family**.

## Album

A filtered, paginated view of a **Family**'s **Moment**s for looking back by month, **Moment Poster**, or **Place Tag**.
_Avoid_: gallery, photo library

## Moment Poster

The **Family Member** who authored a **Moment**.
_Avoid_: author, uploader

## MomentComment

A text reply by an active **Family Member** on a non-deleted **Moment** in their **Family**. Only the comment's author may edit or soft-delete it. Its **clientCommentId** is the author's idempotency key: a retry with the same key and text returns the same comment.

## Media Object

A sanitized photo belonging to a single **Family**, uploaded by an active **Family Member**. All embedded metadata (EXIF, GPS coordinates, device info) is stripped before storage. Access is restricted to active members of the owning family, except that a photo attached to a chat message is readable only by the readers of that conversation, and one attached to nothing is readable only by its uploader.

**Attachment**: a **Media Object** referenced by another object, such as a Moment or a chat photo message. Its reader rule is set by the module that attaches it.

## Place Tag

The optional place name a **Moment Poster** attached to a **Moment**. It is a remembered label, not a verified location or a **Saved Place**.
_Avoid_: moment place, geotag

**Orphan Media Object**:

A **Media Object** that, at its 24-hour mark from upload, is attached to no **Moment** and referenced by no chat message. Media still referenced by a soft-deleted **Moment** is not an orphan.
_Avoid_: unattached media, temporary upload

## Location retention

**Location Sample Retention**:

A **LocationSample** is retained for 24 hours from its server receipt time (`receivedAt`), independent of whether its **ShareSession** is still active. Retention deletes only samples older than 24 hours: a sample received exactly 24 hours ago is not yet eligible.

**ShareSession Tombstone**:

The retained **ShareSession** record after expiry or revocation. It keeps the session's metadata and its unique start command ID so a delayed retry of `POST /shares` still resolves to that session instead of creating a new one. A tombstone holds no coordinates by itself.

**Location Viewer**

A current **Family Member** who has permission to view a **Profile**'s location through at least one active **ShareSession**. Permission is independent of whether the member has viewed the location.

**Data Deletion Request**

A **Profile**'s request for manual deletion of the Profile and its associated personal data.

**Family-wide Audience**

The audience rule that grants every current and future active **Family Member** permission to view a **ShareSession** while it remains active.

**Saved Place**:
A named point with an arrival radius saved by a **Family Member**. A private Saved Place is visible to its creator, while a shared Saved Place is visible to active members of its **Family**.

**Manual Check-in**:
An explicit record of a **Family Member** arriving at or leaving a **Saved Place**. Verification describes whether the submitted fix establishes **Place Proximity**.

## App Language

The language, English or Vietnamese, that a phone shows Family Connect in. It belongs to the phone, not to a **Profile**, so signing out does not change it. It follows the phone's own language until someone chooses one.

Words the app writes for a **Family Member** to send, such as "Arrived at School", are in the sender's App Language and stay that way for every reader.

## Vietnamese names

The Vietnamese interface addresses the reader as "bạn" and uses these names.

| Term | Vietnamese | _Avoid_ |
|---|---|---|
| **Family** | Gia đình | |
| **Family Member** | Thành viên | |
| **Family Owner** | Trưởng nhóm | Chủ gia đình (reads as head of the household) |
| **Family Invite** | Lời mời | |
| **Moment** | Khoảnh khắc | |
| **Album** | Album | |
| **Saved Place** | Địa điểm đã lưu | |
| **Manual Check-in** | Check-in | |
| Location sharing | Chia sẻ vị trí | |
| Quick Status | Trạng thái | |
| Help | Nhờ giúp đỡ | SOS, Khẩn cấp (the app does not guarantee rescue) |
