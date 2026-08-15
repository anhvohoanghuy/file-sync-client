---
phase: 01-service-compatible-sync-client
plan: 07
subsystem: file-sync-security
tags: [filesystem-identity, immutable-snapshot, multipart-upload, cancellation, java-nio]
requires:
  - phase: 01-service-compatible-sync-client
    provides: authenticated multipart lifecycle and initial gap closure from plans 01-01 through 01-06
provides:
  - Root-confined native identity pinning before immutable upload capture
  - Two-pass byte equality with defensive immutable upload parts
  - Exact queued and active multipart settlement before abort
  - Transport-aligned authenticated shutdown window
affects: [phase-verification, filesystem-security, upload-cleanup]
actuals:
  tokens: 14725
  tasks: 2
  commits: 6
tech-stack:
  added: []
  patterns: [native hard-link identity pin, two-pass immutable capture, atomic submission settlement, active-remote barrier]
key-files:
  created:
    - src/main/java/com/example/file_sync_client/file_service/RootConfinedSnapshotService.java
    - src/test/java/com/example/file_sync_client/file_service/RootConfinedSnapshotServiceTests.java
  modified:
    - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
    - src/main/java/com/example/file_sync_client/SyncApplicationRunner.java
    - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
    - src/test/java/com/example/file_sync_client/SyncApplicationRunnerTests.java
key-decisions:
  - "Pin the source with a private same-store hard link, then validate native identity against the currently root-confined source before reading bytes."
  - "Use Files.isSameFile as mandatory native identity on NTFS, where Java 17 reports null fileKey; require matching file keys whenever supplied."
  - "Abort eligibility requires every submission and active remote attempt to settle, without an independent cleanup deadline."
patterns-established:
  - "Wire metadata and bytes derive only from a defensively copied immutable snapshot."
  - "Cancellation owns QUEUED settlement; started wrappers own STARTED settlement in finally."
requirements-completed: [UPLD-01, UPLD-02, ERR-02, TEST-01, TEST-02]
coverage:
  - id: D1
    description: "Parent-component exchanges cannot make external bytes pass root provenance validation."
    requirement: UPLD-01
    verification:
      - kind: unit
        ref: "RootConfinedSnapshotServiceTests#parentSwapBetweenPinAndValidationNeverUploadsExternalBytes"
        status: pass
    human_judgment: false
  - id: D2
    description: "Same-size mutation with restored timestamps cannot produce an accepted snapshot, and accepted parts are immutable."
    requirement: UPLD-01
    verification:
      - kind: unit
        ref: "RootConfinedSnapshotServiceTests#sameSizeMutationWithRestoredTimestampNeverProducesSnapshot+stableSourceProducesImmutableSnapshotAndCleansPin"
        status: pass
    human_judgment: false
  - id: D3
    description: "Abort cannot overtake active transport and queued cancellation settles exactly once while caller interruption is restored."
    requirement: UPLD-02
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests#abortNeverOvertakesPartPastLegacyDeadline+cancelledBeforeStartCountsAsSettledExactlyOnce+interruptedCallerWaitsForActivePartThenRestoresInterrupt"
        status: pass
    human_judgment: false
  - id: D4
    description: "The complete Java 17 suite passes while the sibling service worktree remains exactly unchanged."
    requirement: TEST-02
    verification:
      - kind: integration
        ref: ".\\mvnw.cmd test (69 tests) plus exact before/after service git status comparison"
        status: pass
    human_judgment: false
duration: 16min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 07: Final Concurrency Gap Closure Summary

**Native identity-pinned immutable snapshots and exact multipart settlement close the remaining filesystem and abort-order races.**

## Performance

- **Duration:** 16 min
- **Started:** 2026-08-15T13:47:00+07:00
- **Completed:** 2026-08-15T14:03:00+07:00
- **Tasks:** 2
- **Files modified:** 6

## Accomplishments

- Pinned source identity before post-swap validation and accepted bytes only after two identical complete reads from the private pin.
- Made upload metadata, checksum, size, and part bytes come exclusively from the accepted immutable snapshot.
- Replaced deadline-based multipart cleanup with exact queued/started settlement and an active HTTP-attempt barrier.
- Passed all 69 Maven tests on Java 17 and preserved the sibling service repository's exact pre-existing status.

## Task Commits

1. **Task 1 RED:** `670d6de` (test)
2. **Task 1 GREEN:** `63e1e18` (feat)
3. **Task 2 RED:** `b005d91` (test)
4. **Task 2 GREEN:** `3ec2315` (fix)
5. **Task 1 security completion:** `a8666ac` (fix)
6. **Task 2 deterministic fixture:** `57b660a` (test)

## Files Created/Modified

- `RootConfinedSnapshotService.java` - same-store hard-link pin, native identity proof, owner-only staging, two-pass capture, and defensive immutable snapshot.
- `FileSyncWorker.java` - snapshot-only requests and exact submission/active-attempt settlement.
- `SyncApplicationRunner.java` - named 67-second transport and cleanup shutdown bound.
- Snapshot, worker, and runner tests - deterministic adversarial NTFS/Linux-compatible regressions.

## Decisions Made

- Native file identity, not lexical or resolved path equality, is authoritative at the pin boundary.
- Cleanup waits uninterruptibly for safe settlement, then restores caller interruption and preserves the original failure.
- The phase remains `verifying`; this executor does not close the phase before a fresh audit.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 3 - Platform compatibility] Used native same-file identity when NTFS file keys are unavailable**
- **Found during:** Task 1 GREEN.
- **Issue:** Windows JDK 17 returned `null` from `BasicFileAttributes.fileKey()` for ordinary NTFS files, so a non-null-only rule rejected every valid source.
- **Fix:** Require `Files.isSameFile(source, pin)` for every capture and additionally require equal non-null file keys whenever exposed. This remains native hard-link identity and never falls back to path-only validation.
- **Files modified:** `RootConfinedSnapshotService.java`
- **Verification:** Parent swap/restoration fails before remote traffic; stable NTFS capture passes.
- **Committed in:** `63e1e18`

**2. [Rule 2 - Missing critical functionality] Enforced owner-only staging on Windows**
- **Found during:** Final Task 1 threat scan.
- **Issue:** POSIX permissions were restricted, but inherited Windows ACLs did not guarantee owner-only staging.
- **Fix:** Replace the staging ACL with one inheritable owner-only entry and fail closed if neither POSIX nor ACL permissions are supported.
- **Files modified:** `RootConfinedSnapshotService.java`
- **Verification:** NTFS snapshot regressions and the complete suite pass.
- **Committed in:** `a8666ac`

**Total deviations:** 2 auto-fixed (Rule 2: 1, Rule 3: 1).
**Impact on plan:** Both preserve or strengthen planned identity and staging guarantees without changing the wire contract.

## Issues Encountered

- The first full-suite run exposed a test scheduling race where the second single-threaded task could start before failure release. The fixture now waits until the sibling is observable in the executor queue (`57b660a`).

## User Setup Required

None - no external service configuration or dependency changes are required.

## Next Phase Readiness

All known review findings targeted by 01-07 have executable regression evidence. Phase 1 remains intentionally in `verifying` until a fresh review and verification pass confirms closure.

## Self-Check: PASSED

- Summary and all created files exist on disk.
- All six execution commits exist in git history.
- Focused tracer/task tests and the complete 69-test Java 17 suite pass.
- `FileServiceClient` still declares exactly the eight approved operations.
- Sibling service status after execution exactly equals the captured baseline.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
