---
phase: 01-service-compatible-sync-client
plan: 02
subsystem: lifecycle
tags: [spring-boot, authentication, graceful-shutdown, concurrency, tdd]
requires:
  - phase: 01-service-compatible-sync-client
    plan: 01
    provides: In-memory authenticated session and dynamic worker authorization
provides:
  - Authenticated identity gate before all synchronization startup side effects
  - Atomic worker intake closure and bounded executor shutdown
  - Abort-cleanup window that retains credentials until logout-last
affects: [01-03, 01-04, 01-05, authentication, uploads, lifecycle]
actuals:
  tokens: 5563
  tasks: 2
  commits: 5
tech-stack:
  added: []
  patterns:
    - AuthenticationService startSession as the first runtime side effect
    - Intake-stop then bounded executor wait then logout shutdown ordering
key-files:
  created:
    - src/test/java/com/example/file_sync_client/SyncApplicationRunnerTests.java
  modified:
    - src/main/java/com/example/file_sync_client/SyncApplicationRunner.java
    - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
    - src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java
key-decisions:
  - "Authentication is an explicit startup gate; the returned profile is not persisted in the local manifest."
  - "Shutdown retains the in-memory session through a named bounded executor wait and invokes idempotent logout last."
  - "Worker intake closure is linearized with enqueue so no enqueue can complete after stopAccepting returns."
patterns-established:
  - "Startup order: authenticate and validate identity before reconcile, register, execute, or enqueue."
  - "Shutdown order: stop intake, interrupt tasks, await bounded cleanup, restore interruption if needed, then logout."
requirements-completed: [AUTH-03, AUTH-04, TEST-01, TEST-02]
coverage:
  - id: D1
    description: "Background synchronization starts only after login and current-user validation succeed."
    requirement: AUTH-04
    verification:
      - kind: unit
        ref: "SyncApplicationRunnerTests#startsOnlyAfterAuthenticatedIdentityIsValidated"
        status: pass
      - kind: unit
        ref: "SyncApplicationRunnerTests#rejectedIdentityLeavesSynchronizationCollaboratorsUntouched"
        status: pass
    human_judgment: false
  - id: D2
    description: "Shutdown closes intake and gives interrupted upload abort cleanup a bounded authenticated window before logout."
    requirement: AUTH-03
    verification:
      - kind: unit
        ref: "SyncApplicationRunnerTests#waitsForInFlightAbortBeforeLogout"
        status: pass
      - kind: unit
        ref: "SyncApplicationRunnerTests#stopRejectsNewIntakeAndUsesBoundedWaitBeforeLogout"
        status: pass
      - kind: unit
        ref: "SyncApplicationRunnerTests#interruptedShutdownRestoresInterruptAndStillLogsOutLast"
        status: pass
      - kind: unit
        ref: "SyncApplicationRunnerTests#stoppingIntakeLinearizesWithConcurrentEnqueue"
        status: pass
    human_judgment: false
  - id: D3
    description: "Existing Spring, authentication contract, watcher/manifest-adjacent, and worker tests remain compatible on Java 17."
    requirement: TEST-02
    verification:
      - kind: integration
        ref: ".\\mvnw.cmd test (20 tests)"
        status: pass
    human_judgment: false
duration: 10min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 2: Authenticated Runtime Lifecycle Summary

**Verified identity now gates every synchronization side effect, while bounded graceful shutdown preserves credentials until in-flight abort cleanup finishes.**

## Performance

- **Duration:** 10 min
- **Started:** 2026-08-15T05:13:00Z
- **Completed:** 2026-08-15T05:23:00Z
- **Tasks:** 2
- **Files modified:** 4 production/test files

## Accomplishments

- Made login plus `/users/me` validation the first startup action, with deterministic proof that rejected identity touches no synchronization collaborator.
- Added linearized worker intake closure and a named bounded executor termination wait that restores interruption without skipping logout.
- Proved with latch/future-based tests and no sleeps that interrupted multipart work aborts while authorization remains available and before logout.
- Preserved the full Java 17 Maven suite, including Spring and real Feign contract contexts.

## Task Commits

Each TDD task was committed through RED and GREEN gates:

1. **Task 1 RED: Authenticated startup ordering** - `2b0e40e` (test)
2. **Task 1 GREEN: Verified identity startup gate** - `d2c302b` (feat)
3. **Task 2 RED: Graceful shutdown ordering** - `30f875f` (test)
4. **Task 2 GREEN: Intake closure and bounded cleanup** - `627b7e0` (feat)
5. **Deviation fix: Spring lifecycle test wiring** - `3849239` (fix)

## Files Created/Modified

- `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` - Authenticates first and coordinates intake-stop, interrupt, bounded wait, and logout-last.
- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` - Linearizes enqueue with atomic intake closure while leaving authorization available to active cleanup.
- `src/test/java/com/example/file_sync_client/SyncApplicationRunnerTests.java` - Covers startup rejection, shutdown ordering, timeout, interruption, concurrent intake, and in-flight abort.
- `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` - Isolates multipart transport tests from runtime startup through a Spring test bean override.

## Decisions Made

- The current-user profile is used only as startup authorization evidence and is not copied into manifest persistence.
- A ten-second named timeout bounds runner termination; timeout and interruption both proceed to best-effort logout.
- The intake gate synchronizes the state check with queue offer so `stopAccepting` has a clear concurrency boundary.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 3 - Blocking] Marked the production lifecycle constructor for Spring injection**
- **Found during:** Overall verification after Task 2
- **Issue:** Adding a package-private test constructor made Spring unable to choose a constructor for `SyncApplicationRunner`.
- **Fix:** Marked the production constructor with `@Autowired` while retaining the package-private executor/timeout seam.
- **Files modified:** `SyncApplicationRunner.java`
- **Verification:** The full Spring/Maven suite advanced past bean construction.
- **Committed in:** `3849239`

**2. [Rule 1 - Bug] Isolated multipart HTTP contract tests from authenticated runtime startup**
- **Found during:** Overall verification after Task 2
- **Issue:** The pre-existing multipart-only Spring test intentionally supplied no login credentials, so the newly correct startup gate prevented that unrelated contract context from loading.
- **Fix:** Overrode only `SyncApplicationRunner` with a Mockito Spring test bean in the multipart transport test; authentication contract tests continue to exercise the real runtime gate.
- **Files modified:** `FileSyncClientApplicationTests.java`
- **Verification:** `mvnw.cmd test` passed all 20 tests on JDK 17.
- **Committed in:** `3849239`

---

**Total deviations:** 2 auto-fixed (1 blocking, 1 bug)
**Impact on plan:** Both fixes preserve Spring runtime/test correctness caused directly by lifecycle wiring; no service contract or product scope changed.

## Issues Encountered

- Expected error-level logging appears in the in-flight shutdown test because the worker reports its deliberately interrupted upload after completing abort; assertions prove the lifecycle completes correctly.

## Known Stubs

- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:321` retains the pre-existing `rescanDirectory` no-op because the service exposes no remote reconciliation endpoint. It does not block this lifecycle plan and is already tracked in `.planning/WINDOWS.md`.

## Verification

- `mvnw.cmd -Dtest=SyncApplicationRunnerTests test` on JDK 17: **PASS** (7 tests).
- `mvnw.cmd test` on JDK 17: **PASS** (20 tests).
- TDD gate sequence exists for both tasks: RED commits precede GREEN commits.
- Upstream `E:/Java/file-sync-service` remained read-only; its pre-existing dirty files were not changed by this plan.

## User Setup Required

Provide `FILE_SERVICE_USERNAME` and `FILE_SERVICE_PASSWORD` at runtime as established in Plan 01-01. No new setup is required by this plan.

## Next Phase Readiness

- Plan 01-03 can layer structured API failures and bounded authentication recovery onto the now explicit runtime lifecycle.
- Plan 01-04 can rely on logout occurring only after the runner's bounded in-flight cleanup window.

## Self-Check: PASSED

- All production/test artifacts exist and all five plan commits resolve in Git history.
- Selected lifecycle tests and the complete Maven suite pass on Java 17.
- `.codex/` remains untracked and unstaged; the service repository remains untouched.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
