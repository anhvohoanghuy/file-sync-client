---
phase: 01-service-compatible-sync-client
plan: 05
subsystem: manifest-upload-projection
tags: [jpa, manifest, multipart, deletion, contract-tests, tdd]
requires:
  - phase: 01-service-compatible-sync-client
    plan: 04
    provides: Authenticated operation-safe multipart lifecycle
provides:
  - Durable projection of provider upload initiation and completion outcomes
  - Explicit local-only pending deletion with no unsupported HTTP traffic
  - Consolidated approved endpoint surface and Java 17 regression proof
affects: [manifest, uploads, deletion, endpoint-contracts]
actuals:
  tokens: 9660
  tasks: 3
  commits: 5
tech-stack:
  added: []
  patterns:
    - Transactional root-relative manifest transition methods
    - Reflection-based allowlist test for the complete Feign client surface
key-files:
  created: []
  modified:
    - src/main/java/com/example/file_sync_client/entity/SyncEntry.java
    - src/main/java/com/example/file_sync_client/manifest/ManifestService.java
    - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
    - src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java
    - src/test/java/com/example/file_sync_client/manifest/ManifestServiceTests.java
    - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
    - src/test/java/com/example/file_sync_client/file_service/UploadLifecycleContractTests.java
    - src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java
key-decisions:
  - "Provider upload metadata is stored only on the existing deepest-root manifest row through focused entity transitions."
  - "Definite terminal failures retain initiation diagnostics, while ambiguous initiate or complete responses remain UNKNOWN."
  - "Local deletion stays PENDING_DELETE and the Feign surface contains no remote delete operation."
duration: 7min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 5: Truthful Manifest Outcomes and Compatible Endpoint Surface Summary

**Provider upload results now become durable local manifest state, while unsupported deletion remains explicitly pending without any outbound request.**

## Performance

- **Duration:** 7 min
- **Started:** 2026-08-15T05:52:00Z
- **Completed:** 2026-08-15T05:59:00Z
- **Tasks:** 3
- **Files modified:** 8

## Accomplishments

- Added nullable non-secret upload session, object key, relative path, remote status, and warning columns with focused entity transitions.
- Persisted complete initiation and completion DTO outcomes on the exact existing root-relative manifest row, including server checksum and synchronization time.
- Preserved initiation diagnostics when a definite terminal upload failure becomes `FAILED`, without overwriting ambiguous `UNKNOWN` outcomes.
- Removed the nonexistent `DELETE /files` Feign mapping and retrying worker path; delete events now leave `PENDING_DELETE` untouched and make no client call.
- Consolidated endpoint coverage around the eight approved headless-agent methods and ran all 50 tests successfully on Java 17.

## Task Commits

1. **Task 1 RED: Manifest upload projection contract** - `a40ca9b` (test)
2. **Task 1 GREEN: Durable provider outcome projection** - `0feee9a` (feat)
3. **Task 2 RED: Unsupported deletion absence contract** - `4e73989` (test)
4. **Task 2 GREEN: Local-only pending deletion** - `bdf47ec` (fix)
5. **Task 3: Approved endpoint surface consolidation** - `fc7916e` (test)

## Files Created/Modified

- `SyncEntry.java` - Stores only provider upload metadata and owns focused initiation/completion transitions.
- `ManifestService.java` - Resolves the deepest configured root and applies transactional initiated, completed, and failed transitions to an existing entry.
- `FileSyncWorker.java` - Retains full provider DTOs, persists them at unambiguous boundaries, and treats DELETE as local-only.
- `FileServiceClient.java` - Removes the unsupported remote-delete declaration.
- `ManifestServiceTests.java` - Covers exact metadata projection, diagnostic retention, root isolation, and repeated pending deletion.
- `FileSyncWorkerTests.java` - Covers worker-to-manifest lifecycle links and zero network traffic for DELETE.
- `UploadLifecycleContractTests.java` - Proves exact upload traffic, no DELETE request, and the complete approved method allowlist.
- `FileSyncClientApplicationTests.java` - Restricts the application test to deterministic context wiring.

## Decisions Made

- Provider-returned metadata is durable only after an unambiguous response and never includes credentials, bearer tokens, or refresh tokens.
- A successful completion replaces the initiation object key/status and checksum while retaining the latest initiation relative path and warning.
- Definite terminal failures mark the row `FAILED` without erasing attempted-session diagnostics; transport ambiguity remains `UNKNOWN`.
- Delete events do not invoke authentication or HTTP code and retain the manifest's `PENDING_DELETE` state for a future supported service contract.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 3 - Blocking] Refocused the legacy application contract test when removing DELETE**
- **Found during:** Task 2 verification
- **Issue:** The legacy application test directly called the removed `FileServiceClient.delete` method, preventing all test sources from compiling even for the focused Task 2 suite.
- **Fix:** Applied Task 3's planned refocus early, reducing the class to deterministic Spring context and Feign bean wiring; dedicated contract suites retain all HTTP assertions.
- **Files modified:** `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`
- **Verification:** Focused Task 2 suite and full 50-test Maven suite pass on Java 17.
- **Committed in:** `bdf47ec`

---

**Total deviations:** 1 auto-fixed blocking issue
**Impact on plan:** Work was reordered only; endpoint coverage remains in dedicated auth, error, and upload contract suites.

## Issues Encountered

- Expected warning/error logs appear in deliberate abort-failure and interruption tests; assertions confirm the original failure remains authoritative and lifecycle cleanup is bounded.

## Known Stubs

- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:363` retains the pre-existing `rescanDirectory` no-op because the provider exposes no remote reconciliation endpoint. It remains tracked in `.planning/WINDOWS.md` and is outside this local-to-remote milestone.

## Verification

- `mvnw.cmd -Dtest=ManifestServiceTests,FileSyncWorkerTests test` on JDK 17: **PASS** (19 tests; tracer re-run after GREEN commit).
- `mvnw.cmd -Dtest=FileSyncWorkerTests,ManifestServiceTests,UploadLifecycleContractTests test` on JDK 17: **PASS** (22 tests).
- `mvnw.cmd test` on JDK 17: **PASS** (50 tests).
- `FileServiceClient` exposes exactly login, refresh, logout, current-user, initiate, part, complete, and abort operations.
- `E:/Java/file-sync-service` status output was identical before and after full verification; its pre-existing changes remain untouched.
- `.codex/` remains untracked and unstaged.

## User Setup Required

Continue providing `FILE_SERVICE_USERNAME`, `FILE_SERVICE_PASSWORD`, and the configured device ID at runtime. No new setup is required.

## Next Phase Readiness

- All Phase 1 requirements are implemented and covered by the Java 17 suite.
- Remote delete/list/download/delta/WebSocket behavior remains deferred until the provider publishes those contracts.

## Self-Check: PASSED

- All eight planned production/test artifacts exist and all five task commits resolve in Git history.
- Focused and full verification passed; service worktree status stayed unchanged.
- No credential or token field was added to `SyncEntry`; `.codex/` was not staged.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
