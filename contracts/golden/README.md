# Golden API responses

Contract test between the API and the Android app (#158, SEC-14). Each `*.json`
file here is a real API response body, written by `api/test/golden.e2e-spec.ts`.

- **API side:** the e2e spec calls each endpoint and compares the normalized
  body with its file. A changed response fails the test until the file is
  updated in the same PR. A file that no test writes any more also fails it.
- **Android side:** `GoldenContractTest` (in `app/app/src/test/.../contract/`)
  decodes every file with the production DTO and the app's `Json` settings.
  It fails when a field the DTO reads is missing, renamed, or has another JSON
  type, and when a file has no DTO mapping (or a mapping has no file). Fields
  the DTO does not read are ignored, as in the app (`ignoreUnknownKeys`).

## Regenerate after a deliberate API change

From `api/`, with the test database running:

```sh
UPDATE_GOLDEN=1 bun run test:e2e -- golden
```

Then review the diff of `contracts/golden/` and commit it with the API change.
If a file changed, update the matching Kotlin DTO in the same PR (or open an
issue for the app owner) so the Android test stays green. Delete files for
endpoints that no longer exist by hand: the update run does not remove them.
Run the whole spec: the stale-file check fails when the run is filtered with
`-t`.

## What is normalized

So the files are stable between runs, `normalize()` in
`api/test/support/golden.ts` replaces volatile values with placeholders of the
same JSON type:

| Value                                                | Becomes                                                                           |
| ---------------------------------------------------- | --------------------------------------------------------------------------------- |
| Any UUID (also inside a string, like an email)       | `00000000-0000-4000-8000-00000000000N`, numbered by first appearance in that body |
| ISO timestamps                                       | `2026-01-01T00:00:00.000Z`                                                        |
| `accessToken`, `refreshToken`, `token`, `nextCursor` | `"<key>"` (still a string)                                                        |
| `sizeBytes` (depends on the image encoder build)     | `1024`                                                                            |

`null` stays `null`, so a nullable field keeps its key in the file.

## Adding an endpoint

1. Add a `golden("<name>", response, status)` call to the e2e spec and run the
   update command above.
2. Map `<name>` to its DTO serializer in `GoldenContractTest.dtoByFile`.
