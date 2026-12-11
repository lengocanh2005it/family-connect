# 0001. WebSocket hints work on Fastify + ESM

- **Status:** Proposed (the team confirms or rejects it at the Fri 27/11 checkpoint)
- **Date:** 2026-11-25
- **Task:** W1-B3 (issue #14). Input to the Fri 27/11 GO/NO-GO (work plan, Section 4).

## Question

Can `@nestjs/websockets` with the `ws` adapter run on our stack (NestJS 12, Fastify adapter, native ESM, Node 22) and check a JWT during the handshake? If not, we would use the polling fallback (work plan, Section 8 step 9).

## Finding: it works

Versions tested: `@nestjs/websockets` 12.6.0, `@nestjs/platform-ws` 12.6.0, `ws` 8.23.0, `@nestjs/jwt` 12.0.5.

- The gateway shares the HTTP port with Fastify at `/v1/realtime`. REST keeps working on the same port.
- A valid `Authorization: Bearer <jwt>` header opens the socket. Sending `{"event":"echo","data":…}` returns `{"event":"hint","data":{"type":"echo","userId":…,"echo":…}}`. The hint is a reply to `echo`; nothing is pushed when the socket opens.
- A missing, forged, expired or unsigned (`alg: none`) token is refused **before the upgrade** with HTTP `401`, so no socket is ever opened.
- It works under Jest (ts-jest ESM preset) and in the built `dist/main.js` on plain Node 22.

Evidence: `api/test/realtime.e2e-spec.ts` (6 tests) and `api/src/modules/realtime/presentation/ws-authenticator.spec.ts` (10 tests). When the refusal was removed on purpose, the three refusal tests went red.

## Recommendation

Use WebSocket hints as planned (W2-B2, W3-B3). The polling fallback is not needed. Clients still refetch over REST on resume, because hints are best-effort (architecture, Section 6.2).

## How it is wired, and notes for W2-B2

- **Handshake check lives in a custom adapter** (`JwtWsAdapter`, which extends `WsAdapter`). It checks the token in `ws`'s `verifyClient` hook. A gateway cannot do this itself, because its options are static decorator metadata with no access to DI. Checking in `handleConnection` would accept the socket first and close it afterwards. A refused upgrade is cleaner and easier to test.
- **The adapter must be installed** with `useRealtimeAdapter(app)` in `main.ts` and in every e2e test that boots `AppModule`. Without it, Nest tries to load the default `@nestjs/platform-socket.io` adapter, which is not installed, and the app fails to start. The W1-B1 e2e helpers should do this once. As a backstop, the gateway closes any connection that arrives without an identity (code `1008`).
- **Token in the header only**, never in the query string, because query strings end up in proxy and access logs. OkHttp's `WebSocket` can set headers, so the Android client is not limited by this.
- **`HS256` only**, checked against `JWT_SECRET`. The spike refuses all handshakes and logs a boot warning when the secret is missing.
- **W1-N4:** Require `JWT_SECRET` at API startup. HTTP and WebSocket handshakes share the Auth module's access-token verification port. A new handshake requires an active Auth Session.
- **The echo shape is not the hint contract.** It sends back what the client sent. Real hints carry ids only, with nothing sensitive in the payload (W2-B2). W2-B2 removed the `echo` handler: the client sends nothing.
- **W2-B2:** implement rooms per family or conversation, membership checks, and room exits when membership ends. Stop hint delivery on open sockets when their Auth Session ends or expires, or when the access token expires (done for expiry: the auth port returns the token's deadline and the gateway closes the socket with `4001` then, which also covers a session reaching its end; still open for a session signed out early, because logout raises no signal the gateway can hear, so such a socket lives until its access token expires, at most 15 minutes; a new handshake already needs an active session). Caddy forwards the upgrade in W2-N6.

## Hint contract

The connection, close codes and hint payloads the Android client codes against are in [`docs/contracts/realtime-hints.md`](../contracts/realtime-hints.md) (W2-B2, W3-B3).
