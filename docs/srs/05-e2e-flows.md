# 05. End-to-End Use Cases

## Flow A — Create a family and join with a code

```mermaid
sequenceDiagram
    actor Owner
    participant A as Owner App
    participant S as NestJS API
    participant B as Member App
    actor Member
    Owner->>A: Create family group
    A->>S: createFamily(name)
    S-->>A: familyId + OWNER
    Owner->>A: Create QR invite
    A->>S: createInvite(familyId)
    S-->>A: one-time token + expiry
    Member->>B: Scan QR / enter code
    B->>S: claimInvite(token)
    S->>S: Validate token + membership transaction
    alt Valid
        S-->>B: Joined
        S-->>A: Member added (hint)
    else Invalid / expired / replay
        S-->>B: Error, request a new code
    end
```

## Flow B — Start location sharing, view the map, stop sharing

```mermaid
sequenceDiagram
    actor U as Member A
    participant A as Android A
    participant L as Location Provider
    participant S as NestJS API
    participant B as Android B
    U->>A: Share location with Family for 30 minutes
    A->>A: Check consent & permission
    A->>S: createSharingSession(recipients, expiresAt)
    S-->>A: sessionId
    loop While A is in the foreground and the session is active
        A->>L: Request current location
        L-->>A: lat/lon + accuracy + capturedAt
        A->>S: publishLocation(sessionId, sampleId)
        S->>S: Verify owner/session/expiry
        B->>S: Fetch authorized location / WebSocket hint
        S-->>B: Last authorized fix + timestamps
    end
    U->>A: Stop sharing
    A->>S: revokeSession(sessionId)
    S-->>A: Revoked
    B->>S: Refresh map
    S-->>B: No active shared location
```

**Safeguard:** the WebSocket is only a signal; viewers must fetch through the API, which checks permission. When the network is down, the local stop action must immediately stop collecting and uploading, and the server needs `expires_at` so that sharing is not kept alive indefinitely; the server-side revoke completes once the connection returns.

## Flow C — Post a moment with an attached place

```mermaid
flowchart TD
    A["Open Create Moment"] --> B["Pick a photo and enter a caption"]
    B --> C{"Attach a location?"}
    C -->|No| D["Do not store GPS"]
    C -->|Yes| E["Choose current location or a manual place"]
    E --> F["Preview the location and its viewers"]
    F --> G["Confirm"]
    D --> H["Upload the photo to private storage"]
    G --> H
    H --> I["Create the post with an idempotency key"]
    I --> J["Family feed"]
    J --> K["Comment / Reaction"]
```

## Flow D — Chat while offline

```mermaid
flowchart TD
    A["Compose a message"] --> B["Room stores draft / outbox with clientMessageId"]
    B --> C{"Network available?"}
    C -->|No| D["QUEUED · still visible in the sender's UI"]
    D --> C
    C -->|Yes| E["Send to the server"]
    E --> F{"Server verifies membership?"}
    F -->|No| G["FAILED · no endless retry"]
    F -->|Yes| H["Idempotent insert / return server messageId"]
    H --> I["SENT + sync timeline"]
```

## Flow E — Stale location / no signal

```mermaid
flowchart TD
    A["Viewer opens the map"] --> B["Query active shares + authorized fixes"]
    B --> C{"Active session and valid fix?"}
    C -->|No| D["Not sharing / No location yet"]
    C -->|Yes| E["Read receivedAt, capturedAt, accuracy"]
    E --> F{"Freshness acceptable?"}
    F -->|Yes| G["Show recent location + timestamp"]
    F -->|No| H["STALE / Updated X minutes ago"]
    H --> I["Do not guess GPS off, app closed or uninstalled"]
```
