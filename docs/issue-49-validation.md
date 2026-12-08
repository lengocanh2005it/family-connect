# Issue #49 implementation and validation

Base: `5cab9f7`. Branch: `feature/issue-49-settings-privacy-implementation`.
Worktree: `C:/Users/PC ASUS/orca/workspaces/family-connect/issue-49-settings-privacy-implementation`.
No push, pull request, merge, issue closure or deployment is included.

## Delivered scope

- Mounted authenticated privacy overview, Profile-wide atomic stop and manual deletion-request contracts, then matching Android DTOs.
- One additive migration, `20261208_privacy_controls`, retains command history and deletion-request aliases for the Profile lifetime and cascades on Profile deletion. A partial unique index enforces one pending deletion request per Profile.
- Profile-row locking serializes share creation, first stop execution and deletion submission. Retries do not revoke later consent. A trigger-based HTTP test proves revocation rolls back if command recording fails.
- Privacy viewers use active membership and current display names, with dynamic Family-wide audiences and deduplicated viewers. Departed sharing Profiles no longer expose location payloads to their former Family.
- Stop routes bypass only the minimum-version guard; authentication, owner checks and UUID validation remain enforced.
- Settings provides display-name editing, cached/unverified access, refresh time and viewer/session lists, persistent stop retry, stop-before-sign-out, explicit Sign Out Only, and confirmed manual-deletion submission/receipt.
- The shared location controller cancels capture, suppresses new uploads and new local shares, persists the stop ID and combined sign-out intent, and reconciles uncertain creation before stop confirmation.

## Dependency gap: issue #30

`gh issue view 30 --repo lengocanh2005it/family-connect --json state,title` reports `OPEN`, titled `[W2][API+App] Leave family, transfer ownership, remove a member`.
At the assigned base, `FamilyController` and Android `FamilyRepository` expose create/list/members/invites, not leave, transfer, dissolve or removal commands. No corresponding Android management flow exists to reuse.
Settings links to the existing Family screen and distinguishes Member leave guidance from Owner transfer/dissolve guidance. It cannot perform those missing operations; the Family-leave acceptance criterion is not complete until issue #30 supplies its owned flows and Settings is connected to them. No second ownership model or guessed endpoints are introduced.

## Security mutation evidence

Each mutation was applied individually, the targeted HTTP test went red against real PostgreSQL, and the mutation was restored. Local logs are under `%TEMP%/issue49-mutation-*.log`.

| Removed enforcement | Red test evidence | Log suffix |
| --- | --- | --- |
| Overview's owner Profile filter | Outsider overview contains the owner's session instead of an empty list | `overview` |
| Stop-all's owner Profile filter | Outsider stop changes the owner's active share | `stop` |
| Deletion-key Profile scope | Outsider receives another Profile's resolved receipt | `deletion` |
| Active viewer membership filter | Inactive viewer remains in the overview | `viewers` |
| `GetFamilyLocationsUseCase` membership check | Departed member gets 200 instead of 404 | `membership` |
| `StopShareUseCase` owner check | Outsider gets 204 instead of 404 | `owner` |
| `PrivacyController` JWT guard | Absent, ended and expired Auth Sessions get 200 instead of 401; three failures | `auth` |

The coordinator's separate Standards and Spec review, including second-person line-by-line security review, remains required before merge.

## Validation commands

API commands run from `api/` against a dedicated local PostgreSQL 17 test database:

```text
bun run lint
bun run typecheck
bun run test --runInBand
bun run test:e2e --runInBand
bunx prisma migrate status
```

Android commands run from `app/`, with the installed SDK at `E:/Android/SDK`:

```text
JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=2
./gradlew.bat assembleDebug assembleDebugAndroidTest lintDebug testDebugUnitTest --continue --no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx768m -XX:ReservedCodeCacheSize=128m -Dfile.encoding=UTF-8" -Pkotlin.compiler.execution.strategy=in-process
./gradlew.bat connectedDebugAndroidTest --no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx512m -XX:ReservedCodeCacheSize=128m -Dfile.encoding=UTF-8" -Pkotlin.compiler.execution.strategy=in-process
```

Initial simultaneous validation exhausted Windows memory: Prisma reported memory-allocation failures and the Gradle JVM reported native allocation failure. Final runs serialize API and Android checks and bound Gradle workers/heap without changing project configuration.

### Final results

- API lint and typecheck pass; unit tests: 32 suites, 240 tests passed. PostgreSQL HTTP e2e: 15 suites, 259 tests passed, including 13 privacy tests and the route-security matrix. Migration status: 11 migrations, database up to date.
- Android `assembleDebug` and `assembleDebugAndroidTest` pass. `lintDebug` completes with 0 errors and 46 warnings. Unit tests: 354 total, 352 passed, only the two baseline DataStore failures described below; no test errors. Settings ViewModel: 9/9 passed; location controller: 52/52 passed.
- `connectedDebugAndroidTest` fails with `DeviceException: No connected devices!`; no Compose device pass is claimed.
- Both `git diff --check` and `git diff --cached --check` pass. The staged diff contains only the intentional 28 implementation/test/report files; repository-wide formatting noise was restored, not committed.
- Local final logs: `%TEMP%/issue49-api-unit-verified.log`, `%TEMP%/issue49-api-e2e-final-verified.log`, `%TEMP%/issue49-android-final-verified.log`, `%TEMP%/issue49-compose-device-verified.log`. The initial out-of-memory runs are not counted as passing evidence.

### Baseline Windows DataStore evidence

The two `LocalActiveShareStoreTest` failures are `pendingSampleAndConfirmedShareSurviveClosingTheDataStore` and `unreadableRecordsAreDroppedInsteadOfThrowing`, both `IOException: Unable to rename ...preferences_pb.tmp ...preferences_pb` in AndroidX `FileStorage`.
The unchanged baseline checkout at `E:/family-connect`, verified with `git rev-parse --short HEAD` as `5cab9f7`, reproduces both failures using `./gradlew.bat testDebugUnitTest --tests '*LocalActiveShareStoreTest' --no-daemon`.
Its XML evidence is `E:/family-connect/app/app/build/test-results/testDebugUnitTest/TEST-com.familyconnect.app.core.location.LocalActiveShareStoreTest.xml`, timestamp `2026-12-08T17:21:16`, two tests and two failures. These platform failures prevent a green on-disk persistence test on this Windows host; fake-store restart and command-reuse tests run separately.

### Compose device limitation

`E:/Android/SDK/platform-tools/adb.exe devices` lists no connected device or emulator. The Compose smoke test is compiled into the instrumentation APK; actual rendering/interaction requires a device run.

## Changed files

- API schema/migration: `api/prisma/schema.prisma`, `api/prisma/migrations/20261208_privacy_controls/migration.sql`.
- API port/adapter/contract: `api/src/modules/location/application/privacy.repository.ts`, `api/src/modules/location/infrastructure/prisma-privacy.repository.ts`, `api/src/modules/location/presentation/dto/privacy.dto.ts`, `api/src/modules/location/presentation/privacy.controller.ts`.
- API integration: `api/src/modules/location/location.module.ts`, `api/src/modules/location/infrastructure/prisma-location-share.repository.ts`, `api/src/modules/location/presentation/location-shares.controller.ts`.
- API tests: `api/test/privacy.e2e-spec.ts`, `api/test/route-security.e2e-spec.ts`.
- Android API/DI: `app/app/src/main/java/com/familyconnect/app/api/profile/SettingsRepository.kt`, `app/app/src/main/java/com/familyconnect/app/api/location/LocationShareRepository.kt`, `app/app/src/main/java/com/familyconnect/app/di/SettingsModule.kt`, `app/app/src/main/java/com/familyconnect/app/di/LocationShareModule.kt`.
- Android lifecycle/storage: `app/app/src/main/java/com/familyconnect/app/core/location/ProfileSharingControls.kt`, `app/app/src/main/java/com/familyconnect/app/core/location/ActiveShareStore.kt`, `app/app/src/main/java/com/familyconnect/app/core/location/LocationSharingController.kt`, `app/app/src/main/java/com/familyconnect/app/ui/settings/SettingsStore.kt`.
- Android UI/navigation: `app/app/src/main/java/com/familyconnect/app/ui/settings/SettingsViewModel.kt`, `app/app/src/main/java/com/familyconnect/app/ui/settings/SettingsScreen.kt`, `app/app/src/main/java/com/familyconnect/app/ui/navigation/ConnectNavHost.kt`.
- Android tests: `app/app/src/test/java/com/familyconnect/app/ui/settings/SettingsViewModelTest.kt`, `app/app/src/test/java/com/familyconnect/app/core/location/LocationSharingControllerTest.kt`, `app/app/src/test/java/com/familyconnect/app/core/location/LocationSharingFakes.kt`, `app/app/src/test/java/com/familyconnect/app/core/location/LocalActiveShareStoreTest.kt`, `app/app/src/androidTest/java/com/familyconnect/app/ui/settings/SettingsScreenTest.kt`.
- This validation report: `docs/issue-49-validation.md`.
