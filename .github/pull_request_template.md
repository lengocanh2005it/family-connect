## What

<!-- One task, one PR. Link the issue it closes. -->

Closes #

## Why / how

<!-- Short summary. Mention contract changes, new dependencies (and why), and migrations. -->

## Checklist

- [ ] Checks green locally and in CI for the parts this PR touches (or N/A for docs-only):
  - API: `bun run lint`, `bun run typecheck`, `bun run test`, plus `bun run test:e2e` when endpoints change
  - Android: lint and unit tests
- [ ] Swagger updated for any new or changed endpoint (or N/A)
- [ ] Outsider test added or kept passing: a user from another family gets `404` on every new or changed sensitive endpoint (or N/A)
- [ ] Security tests can fail: reviewer broke the rule once and saw the test go red (or N/A)
- [ ] Security-critical code (auth, `FamilyAccessPolicy`, invite claim, revocation, media, WebSocket rooms, idempotency, token refresh, secrets) read line by line by a second person (or N/A)
- [ ] No secrets or real personal data in code, fixtures or agent prompts
- [ ] PR is under ~400 changed lines, or the reason it isn't is stated above
- [ ] I can explain this change
