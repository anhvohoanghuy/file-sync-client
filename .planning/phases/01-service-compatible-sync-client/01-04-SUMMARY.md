---
phase: 01-service-compatible-sync-client
plan: 04
subsystem: multipart-upload-lifecycle
tags: [openfeign, multipart, authentication, retry, manifest, tdd]
requires:
  - phase: 01-service-compatible-sync-client
    plan: 03
    provides: Operation-safe authenticated remote execution and typed failures
provides:
  - Authenticated initiate, part, complete, and abort orchestration
  - Deterministic UNSUPPORTED and UNKNOWN manifest transitions
  - Exact HTTP contract coverage for every upload endpoint
affects: [01-05, uploads, manifest, shutdown]
actuals:
  tokens: 12638
  tasks: 2
  commits: 6
tech-stack:
  added: []
  patterns:
    - Operation-safety mode selected at each multipart boundary
    - Ambiguous non-idempotent outcomes persisted without cleanup replay
key-files:
  created:
    - src/test/java/com/example/file_sync_client/file_service/UploadLifecycleContractTests.java
    - src/test/java/com/example/file_sync_client/manifest/ManifestServiceTests.java
  modified:
    - src/main/java/com/example/file_sync_client/entity/SyncStatus.java
    - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
    - src/main/java/com/example/file_sync_client/manifest/ManifestService.java
    - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
    - src/test/java/com/example/file_sync_client/SyncApplicationRunnerTests.java
key-decisions:
  - "Zero-byte files stop at the local manifest boundary as UNSUPPORTED before checksum calculation or HTTP initiation."
  - "Lost initiate or complete responses become UNKNOWN; initiate cannot abort without an ID and complete cannot abort because remote commit may have succeeded."
  - "Only part upload is idempotently retried; abort is single-attempt best-effort cleanup that never replaces the primary failure."
patterns-established:
  - "Multipart safety: initiate/complete use NON_IDEMPOTENT, part uses IDEMPOTENT, and abort uses BEST_EFFORT_CLEANUP."
  - "Terminal cleanup: cancel sibling parts, preserve interruption, and abort exactly once only with a trustworthy upload ID."
requirements-completed: [UPLD-01, UPLD-02, ERR-02, TEST-01]
coverage:
  - id: D1
    description: "Zero-byte and lost non-idempotent upload outcomes become deterministic local states without unsafe HTTP calls."
    requirement: UPLD-01
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests#zeroByteFileIsUnsupportedWithoutRemoteCall+lostInitiateResponseIsUnknownWithoutReplayOrAbort+lostCompleteResponseIsUnknownWithoutReplayOrAbort"
        status: pass
      - kind: unit
        ref: "ManifestServiceTests"
        status: pass
    human_judgment: false
  - id: D2
    description: "Multipart success uses exact provider contracts and terminal post-initiation failures abort once without masking the original outcome."
    requirement: UPLD-02
    verification:
      - kind: integration
        ref: "UploadLifecycleContractTests"
        status: pass
      - kind: unit
        ref: "FileSyncWorkerTests"
        status: pass
    human_judgment: false
  - id: D3
    description: "Only idempotent part calls receive bounded transient retry while auth replay and interruption remain bounded and explicit."
    requirement: ERR-02
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests#retriesPartThreeTimesBeforeAbortingUpload+definiteAuthenticationRejectionRefreshesAndReplaysOnce+interruptionRestoresStatusCancelsPartAndAbortsOnce"
        status: pass
    human_judgment: false
duration: 11min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 4: Authenticated Multipart Lifecycle Summary

**Every upload boundary now uses current session authentication with operation-safe retry, terminal abort, and deterministic local handling for unsupported or ambiguous outcomes.**

## Performance

- **Duration:** 11 min
- **Started:** 2026-08-15T05:39:52Z
- **Completed:** 2026-08-15T05:50:22Z
- **Tasks:** 2
- **Files modified:** 7 production/test files

## Accomplishments

- Added zero-byte rejection before checksum or network access and transactional `UNSUPPORTED`/`UNKNOWN` manifest transitions.
- Routed initiate, part, complete, and abort through explicit non-idempotent, idempotent, and best-effort cleanup policies.
- Added real-Feign HTTP coverage for all four provider upload routes, including bearer/device headers, JSON bodies, octet-stream content type, and positive content length.
- Proved bounded transient retry, definite auth replay, terminal 400/409/404 cleanup, abort failure isolation, cancellation, and interrupt preservation.

## Task Commits

Each TDD task was committed through RED and GREEN gates:

1. **Task 1 RED: Ambiguous local-state tracer** - `89dc332` (test)
2. **Task 1 GREEN: Deterministic unsupported/unknown outcomes** - `1242619` (feat)
3. **Task 2 RED: Multipart safety and HTTP contracts** - `8b04b49` (test)
4. **Task 2 GREEN: Operation-safe multipart lifecycle** - `f0db132` (feat)
5. **Deviation fix: Lifecycle auth test wiring** - `e8f7250` (fix)
6. **Refactor: Explicit non-null worker dependencies** - `33461a4` (refactor)

## Files Created/Modified

- `SyncStatus.java` - Adds explicit `UNSUPPORTED` and `UNKNOWN` states.
- `ManifestService.java` - Resolves an existing root/path entry and applies focused transactional status transitions.
- `FileSyncWorker.java` - Enforces zero-byte, ambiguity, retry, authentication, cancellation, and abort semantics.
- `UploadLifecycleContractTests.java` - Verifies exact HTTP contracts for initiate, part, complete, and abort.
- `ManifestServiceTests.java` - Verifies root/path status resolution and persistence.
- `FileSyncWorkerTests.java` - Covers multipart success and all planned failure/recovery paths.
- `SyncApplicationRunnerTests.java` - Keeps in-flight abort-before-logout coverage aligned with generation-aware authorization.

## Decisions Made

- Zero-byte files are locally unsupported because the provider requires a positive part body and cannot complete an upload with no parts.
- Transport loss at initiate or complete is never replayed: no upload ID exists after ambiguous initiate, and ambiguous complete may already be committed remotely.
- Definite terminal failures after a known upload ID invoke one best-effort abort; cleanup failures are logged but never replace the original upload cause.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Bug] Updated lifecycle test authentication wiring**
- **Found during:** Full-suite verification after Task 2
- **Issue:** The existing shutdown test stubbed the legacy header accessor, so the new generation-aware executor received no authorization context.
- **Fix:** Stubbed the immutable authorization context while retaining the real abort-before-logout path.
- **Files modified:** `SyncApplicationRunnerTests.java`
- **Verification:** Selected shutdown test and full Maven suite pass.
- **Committed in:** `e8f7250`

**2. [Rule 2 - Missing Critical] Removed nullable recovery collaborators**
- **Found during:** Task 2 stub/threat scan
- **Issue:** A temporary compatibility constructor allowed production worker instances without a manifest service, weakening the required invariant.
- **Fix:** Required `RemoteCallExecutor` and `ManifestService` in every worker construction and updated focused tests explicitly.
- **Files modified:** `FileSyncWorker.java`, `FileSyncWorkerTests.java`, `SyncApplicationRunnerTests.java`
- **Verification:** Full Maven suite passes all 45 tests.
- **Committed in:** `33461a4`

---

**Total deviations:** 2 auto-fixed (1 bug, 1 missing critical invariant)
**Impact on plan:** Both changes preserve the required authenticated lifecycle and prevent test-only wiring from weakening production dependency guarantees.

## Issues Encountered

- Expected warning/error logs occur in abort-failure and deliberate interruption tests; assertions prove cleanup does not mask the original failure and shutdown ordering remains correct.

## Known Stubs

- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:382` retains the pre-existing `rescanDirectory` no-op because the service exposes no reconciliation endpoint. It remains tracked in `.planning/WINDOWS.md` and does not block this local-to-remote upload plan.

## Verification

- `mvnw.cmd -Dtest=FileSyncWorkerTests,UploadLifecycleContractTests,ManifestServiceTests test` on JDK 17: **PASS** (17 tests).
- `mvnw.cmd test` on JDK 17: **PASS** (45 tests).
- Both tasks have RED-before-GREEN commit sequences.
- `E:/Java/file-sync-service` remained read-only; its pre-existing dirty worktree was not changed.
- `.codex/` remains untracked and unstaged.

## User Setup Required

None beyond the credentials and device ID established in Plan 01-01.

## Next Phase Readiness

- Plan 01-05 can persist provider success metadata and definite failure states on top of the now-safe lifecycle.
- Unsupported remote deletion remains isolated for removal and explicit pending state handling in Plan 01-05.

## Self-Check: PASSED

- All production/test artifacts exist and all six plan commits resolve in Git history.
- Selected and full Java 17 verification passed.
- The upstream service worktree remains untouched and `.codex/` remains unstaged.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
