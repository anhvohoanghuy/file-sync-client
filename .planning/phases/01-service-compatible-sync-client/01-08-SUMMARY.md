---
phase: 01-service-compatible-sync-client
plan: 08
subsystem: multipart-upload
tags: [executor-rejection, cancellation, settlement, abort-ordering]
requires:
  - phase: 01-service-compatible-sync-client
    provides: exact multipart settlement and active-attempt barrier from plan 01-07
provides:
  - Submit-time rejection routed through exact multipart cancellation and settlement
  - Deterministic accepted-first/rejected-later and executor-shutdown regressions
affects: [phase-verification, upload-cleanup, graceful-shutdown]
actuals:
  tokens: 3673
  tasks: 1
  commits: 3
tech-stack:
  added: []
  patterns: [pre-accounted submissions, shared cancel-and-await path, deterministic executor gates]
key-files:
  created: []
  modified:
    - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
    - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
key-decisions:
  - "Account every planned part before the first executor submit so rejected and never-submitted states have exact settlement ownership."
  - "Route submit-time RuntimeException through the same cancellation and uninterruptible active-attempt barrier as Future failures."
patterns-established:
  - "Accepted wrappers settle in finally; rejected and unsubmitted queued states settle synchronously during cancellation."
requirements-completed: [UPLD-02, ERR-02, TEST-01, TEST-02]
coverage:
  - id: D1
    description: "Submit rejection cannot allow abort to overtake an accepted active part request."
    requirement: UPLD-02
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests#submitRejectionWaitsForAcceptedActivePartBeforeAbort"
        status: pass
    human_judgment: false
  - id: D2
    description: "Executor shutdown before first submit settles locally with zero part traffic and one abort."
    requirement: ERR-02
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests#executorShutdownBeforeFirstSubmitSettlesWithoutPartTraffic"
        status: pass
    human_judgment: false
  - id: D3
    description: "Complete Java 17 regression remains green without changing the sibling service worktree."
    requirement: TEST-02
    verification:
      - kind: integration
        ref: ".\\mvnw.cmd test (71 tests) plus exact service status comparison"
        status: pass
    human_judgment: false
duration: 7min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 08: Submit Rejection Gap Closure Summary

**Executor submit rejection now settles accepted, rejected, and unsubmitted multipart work before the existing single abort path.**

## Performance

- **Duration:** 7 min
- **Started:** 2026-08-15T14:14:00+07:00
- **Completed:** 2026-08-15T14:21:00+07:00
- **Tasks:** 1
- **Files modified:** 2

## Accomplishments

- Pre-accounted all planned submissions so a rejection before `Future` creation cannot strand the settlement latch.
- Preserved the original `RejectedExecutionException` and caller interrupt while waiting for accepted active HTTP work before abort.
- Added deterministic accepted-first/rejected-later and shutdown-before-first-submit coverage.
- Passed all 71 Java 17 tests while preserving the sibling service repository's exact status.

## Task Commits

1. **Task 1 RED:** `c8a713f` (test)
2. **Task 1 GREEN:** `b3c83bd` (fix)
3. **Deterministic regression fixture:** `ee28f17` (test)

## Files Created/Modified

- `FileSyncWorker.java` - pre-accounted submissions and shared submit/Future failure cancellation barrier.
- `FileSyncWorkerTests.java` - deterministic rejecting and paused executors for exact race coverage.

## Decisions Made

- Submission is part of the multipart state machine; failure before a `Future` exists must use the same settlement barrier as failure after start.
- Runtime rejection remains the primary failure; cleanup does not replace it or clear interruption.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Test race] Pinned the existing cancelled-before-start fixture at the executor boundary**
- **Found during:** Full-suite verification.
- **Issue:** A normal single-thread executor could dequeue the sibling after part 1 completed but before the coordinator observed failure, making the intended queued-before-start case scheduler-dependent.
- **Fix:** Pause the worker in `afterExecute` until the coordinator has cancelled and settled the queued sibling.
- **Files modified:** `FileSyncWorkerTests.java`
- **Verification:** All 25 worker tests and the 71-test suite pass.
- **Committed in:** `ee28f17`

**Total deviations:** 1 auto-fixed (Rule 1: 1).
**Impact on plan:** Production scope is unchanged; the adversarial regression is now deterministic.

## Issues Encountered

None beyond the corrected deterministic fixture race.

## Remaining OS Atomicity Limits

- A process running with the same OS identity as the client can generally read or modify client-owned staging and source inodes; owner-only permissions separate other principals, not hostile code under the same principal.
- Java NIO hard-link identity plus two identical reads detects the planned parent exchange and ordinary concurrent mutation cases, but it is not a transactional filesystem snapshot, oplock, lease, or native volume snapshot.
- A same-privilege actor able to create hard links or coordinate identical mutations across both complete reads may exceed the guarantees available through portable Java 17 NIO. Closing that boundary would require OS-specific isolation or snapshot facilities and is intentionally outside 01-08.

## User Setup Required

None.

## Next Phase Readiness

The deterministic submit-rejection verifier gap is closed. Phase 1 remains `verifying` until a fresh audit confirms closure.

## Self-Check: PASSED

- Plan, summary, and all three execution commits exist.
- Focused tests and all 71 Java 17 tests pass.
- Service status after execution exactly matches the captured baseline.
- Client worktree contains only the preserved untracked `.codex/` directory.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
