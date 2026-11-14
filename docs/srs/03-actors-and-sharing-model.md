# 03. Actors, Permissions and Sharing Model

## 3.1. Actors

| Actor | Permissions |
|---|---|
| Guest | Register, log in, receive an invite link/code |
| Family Owner | Create/rename the group, issue/revoke invites, remove members, manage shared places if allowed |
| Family Member | View permitted content, send messages, post moments, start/stop sharing their own location |
| System | Sync data, fan out updates, verify tokens/membership, compute freshness and visibility |

There is no `CHILD` role that forces someone to be tracked. If the UI shows labels such as "Child / Mom / Dad", they are display-only relationships and never change location permissions.

## 3.2. Access control matrix

| Action | Owner | Member | Outside the group |
|---|---|---|---|
| View the member list | Yes | Yes | No |
| Create a family invite | Yes | Depends on policy, default No | No |
| View a member's location | Only while that person is sharing with them | Same | No |
| Turn on location sharing for another account | No | No | No |
| Create/edit/delete a moment | Edit/delete own posts | Edit/delete own posts | No |
| Remove violating content | Yes, if internal moderation is designed | No | No |
| Message in the group | Yes | Yes | No |
| Delete the group / remove a member | Yes | No | No |

## 3.3. Location-sharing state machine

```mermaid
stateDiagram-v2
    [*] --> OFF
    OFF --> ACTIVE: User turns sharing on
    ACTIVE --> PAUSED: Manual pause
    PAUSED --> ACTIVE: Resume
    ACTIVE --> OFF: Stop / session expired
    PAUSED --> OFF: Stop / session expired
    ACTIVE --> DEGRADED: Missing permission / GPS / network
    DEGRADED --> ACTIVE: Recovered while the session is still valid
    DEGRADED --> OFF: Stop / session expired
```

In **OFF/PAUSED**, the location must **no longer be returned to viewers** through the API, per the agreed policy. A stale marker that still sits in a receiver's cache must not be treated as the current location and must be hidden or removed on a revoke/refresh event. A session has an `expires_at` that the server checks; it does not depend on a worker running at the exact second.
