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
- **`HS256` only**, checked against `JWT_SECRET`. If `JWT_SECRET` is not set, every handshake is refused and a warning is logged at boot (fail closed).
- **Temporary:** `RealtimeModule` registers its own `JwtModule`. Once W1-N4 (auth) lands, token checking should move behind the auth module's application port, so there is one place that checks access tokens.
- **The echo shape is not the hint contract.** It sends back what the client sent. Real hints carry ids only, with nothing sensitive in the payload (W2-B2).
- **Not covered by the spike:** rooms per family or conversation, membership checks, leaving a room when membership ends, and token expiry while a socket stays open. All of these belong to W2-B2. Caddy also has to forward the upgrade (W2-N6).
