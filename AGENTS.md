## Working with AI agents

These rules come from the work plan (`docs/srs/10-work-plan.md`, section 2). The PR template (`.github/pull_request_template.md`) turns the testing, security and "can explain" rules into a checklist; the rest are followed by convention and checked in review.

### Scope

- **One task, one branch, one PR.** Run each agent in its own git worktree or branch so parallel agents never edit the same checkout. Keep a PR under about 400 changed lines; split larger work.
- **Work from the contract, not a guess.** Start from the issue, the spec (`F`-number in `docs/srs/`) and the Swagger contract. When the contract must change, update Swagger first, then tell the consumer. Kotlin DTOs must match OpenAPI.
- **Run the checks before opening a PR.** API: `bun run lint`, `bun run typecheck`, `bun run test` (and `bun run test:e2e` when endpoints change), all from `api/`. CI is the final judge, not the agent's report.

### Security

- **Every sensitive endpoint has an outsider test**: a user from another family gets `404`. Whoever writes the endpoint writes the test, and adds the route to `ROUTES` in `api/test/route-security.e2e-spec.ts` (an outsider case, or an exemption with a reason); CI fails on a route with no entry.
- **A security test must be able to fail.** For every outsider or revocation test, the reviewer breaks the rule once (for example, removes the membership check) and confirms the test goes red. A test that passes on broken code is worthless.
- **Security-critical code is read line by line by a second person**, never merged on a green CI alone: auth, `FamilyAccessPolicy`, invite claim, revocation, media access, WebSocket rooms, idempotency, token refresh and secrets.
- **No secrets and no real data in prompts.** Never paste the Maps key, JWT secret, database password or release keystore into an agent. Use test accounts and synthetic coordinates only.

### Correctness

- **Verify what the agent claims.** Check library versions, API names and Android permission rules against official documentation or by building. Do not accept a version number or an API from memory.
- **New dependencies** start on the current stable major, and the PR says why the dependency is needed.
- **`api/prisma/schema.prisma` has one gatekeeper** (Ngọc Anh). Add your module's models in your own PR, one migration per PR named `YYYYMMDD_<module>_<change>`. Never edit a merged migration.
- **Cross-module calls go through application ports**, never by importing another module's infrastructure.
- **Android screens** follow the template screen (ViewModel + StateFlow + sealed UI state). Every ViewModel with logic has a unit test (fake repository + Turbine).

### Ownership

- **The author can explain the PR.** In week 4 each member walks the team through their module. Code that nobody can explain gets simplified or rewritten.
- **Labels follow the task.** `ready-for-agent` means a clear spec and tests. `ready-for-human` means a person is needed at a device, an account, a shop or a keystore.

## Agent skills

### Issue tracker

Issues live in GitHub Issues for `lengocanh2005it/family-connect`, via the `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage labels

Default five-role vocabulary: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.
