---
status: accepted
---

# Error envelope

API errors use one JSON shape: `{ "code": "...", "message": "..." }`. Domain errors map to 403, 404, 409, and 410; validation, authentication, and unexpected errors use the same shape.

The project docs disagreed: issue #15 and the work plan required `{ code, message }`, while `docs/srs/06-api-versioning.md` and `ErrorResponseDto` allowed optional `details`. We chose the smaller contract because this is a public API shape that is hard to change later. Debug details are omitted; if diagnostics become necessary, add a separate mechanism that does not alter this envelope.
