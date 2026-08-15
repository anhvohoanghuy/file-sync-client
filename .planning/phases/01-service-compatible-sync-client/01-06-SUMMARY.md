---
phase: 01-service-compatible-sync-client
plan: 06
subsystem: file-sync-security
tags: [multipart-upload, manifest, filesystem, authentication, error-safety]
requires:
  - phase: 01-service-compatible-sync-client
    provides: authenticated multipart lifecycle and truthful manifest projection from plans 01-01 through 01-05
provides:
  - Failure-safe manifest boundaries for confirmed initiate and complete outcomes
  - Stable root-confined no-follow file snapshots and bounded multipart settlement
  - HTTPS-first credential transport and refresh-expiry single-flight relogin
  - Closed provider-code allowlist with generic provider error text
affects: [phase-verification, upload-recovery, authentication, diagnostics]
actuals:
  tokens: 16854
  tasks: 3
  commits: 6
tech-stack:
  added: []
  patterns: [pre-completion reconciliation marker, stable handle snapshot, bounded settlement barrier, atomic relogin generation]
key-files:
  created: []
  modified:
    - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
    - src/main/java/com/example/file_sync_client/manifest/ManifestService.java
    - src/main/java/com/example/file_sync_client/entity/SyncEntry.java
    - src/main/java/com/example/file_sync_client/file_service/AuthenticationService.java
    - src/main/java/com/example/file_sync_client/config/FileServiceProperties.java
    - src/main/java/com/example/file_sync_client/file_service/error/FileServiceErrorDecoder.java
key-decisions:
  - "Persist COMPLETING/UNKNOWN before the non-idempotent complete call, and never abort after completion is confirmed."
  - "Derive upload bytes, size, and checksum from one no-follow stable handle inside the deepest real configured root."
  - "Permit plaintext service transport only to exact loopback hosts while the dev profile is active."
patterns-established:
  - "Remote side effects and local projections use disjoint failure scopes."
  - "Refresh-expired sessions re-login and validate identity under the existing generation lock."
requirements-completed: [AUTH-01, AUTH-02, UPLD-01, UPLD-02, UPLD-03, ERR-01, TEST-01, TEST-02]
coverage:
  - id: D1
    description: "Confirmed upload outcomes remain truthful across local manifest write failures and FILE-to-DIRECTORY replacement."
    requirement: UPLD-02
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests#initiationProjectionFailureAbortsConfirmedUploadOnce+completionProjectionFailureNeverAbortsConfirmedCompletion+preCompletionMarkerFailureAbortsWithoutCallingComplete; ManifestServiceTests#fileToDirectoryTransitionClearsRemoteMetadata"
        status: pass
    human_judgment: false
  - id: D2
    description: "Uploads use stable root-confined snapshots, wait for multipart settlement, and suppress provider-controlled error prose."
    requirement: ERR-01
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests#rejectsSymlinkSwapWithoutRemoteCall+changingFileNeverInitiatesMixedSnapshot+abortWaitsForAllPartTasksToSettle; ErrorHandlingContractTests#bareProviderTokensNeverReachExceptionOrLogs"
        status: pass
    human_judgment: false
  - id: D3
    description: "Credential transport is HTTPS-first and expired refresh sessions recover through one identity-validated relogin generation."
    requirement: AUTH-02
    verification:
      - kind: integration
        ref: ".\\mvnw.cmd -Dtest=AuthenticationServiceTests,AuthFlowContractTests test"
        status: pass
    human_judgment: false
  - id: D4
    description: "The complete Java 17 suite passes while the sibling service worktree remains byte-for-byte unchanged by status snapshot."
    requirement: TEST-02
    verification:
      - kind: integration
        ref: ".\\mvnw.cmd test (62 tests) plus before/after service git status comparison"
        status: pass
    human_judgment: false
duration: 12min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 06: Verification Gap Closure Summary

**Upload state, filesystem capture, provider diagnostics, and session recovery now fail closed at every review-identified boundary.**

## Performance

- **Duration:** 12 min
- **Started:** 2026-08-15T13:21:12+07:00
- **Completed:** 2026-08-15T13:32:39+07:00
- **Tasks:** 3
- **Files modified:** 13

## Accomplishments

- Closed the UPLD-02 projection gap with exact abort behavior before completion and conservative recovery state around non-idempotent completion.
- Prevented external-link and changing-file uploads, serialized cleanup behind bounded part settlement, and removed provider prose from exception surfaces.
- Enforced HTTPS origins except explicit dev loopback and added atomic identity-validated relogin when refresh metadata is expired.
- Passed all 62 Maven tests on Java 17 and preserved the sibling service repository's exact pre-existing status.

## Task Commits

1. **Task 1 RED:** `dc78420` (test)
2. **Task 1 GREEN:** `ab0a143` (fix)
3. **Task 2 RED:** `7d05ab4` (test)
4. **Task 2 GREEN:** `095f13d` (fix)
5. **Task 3 RED:** `4f6a803` (test)
6. **Task 3 GREEN:** `da40850` (fix)

## Files Created/Modified

- `FileSyncWorker.java` - explicit side-effect phases, stable snapshots, and part-settlement barrier.
- `ManifestService.java` / `SyncEntry.java` - durable COMPLETING marker and complete file-metadata clearing.
- `AuthenticationService.java` / `FileServiceProperties.java` - origin policy and refresh-expiry relogin.
- `FileServiceErrorDecoder.java` / `ServiceApiException.java` - closed safe-code vocabulary and generic throwable text.
- Contract and unit tests - adversarial coverage for all four critical and four warning findings.

## Decisions Made

- A confirmed complete response is authoritative even if its local projection fails; cleanup is prohibited after that point.
- Snapshot instability is a local terminal attempt with zero remote initiation, bounded to three capture attempts.
- Relogin candidates are published only after `/users/me` validation succeeds.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 3 - Test environment] Used a Windows junction fallback for the external-link fixture**
- **Found during:** Task 2
- **Issue:** Windows denied unprivileged symbolic-link creation in the Maven process.
- **Fix:** The test uses a standard symbolic link where supported and an unprivileged directory junction on Windows, exercising the same real-parent escape boundary.
- **Files modified:** `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`
- **Verification:** Focused Task 2 tests and the complete 62-test suite pass.
- **Committed in:** `095f13d`

**Total deviations:** 1 auto-fixed (Rule 3: 1).
**Impact on plan:** Production scope and security semantics are unchanged; only the portable adversarial fixture differs.

## Issues Encountered

None beyond the resolved Windows test-fixture restriction.

## User Setup Required

Production deployments must provide an HTTPS `FILE_SERVICE_URL`. Local plaintext loopback testing additionally requires the Spring `dev` profile.

## Next Phase Readiness

Plan execution is complete and ready for a fresh Phase 1 verification/review pass. The phase is intentionally not marked verified or closed by this executor.

## Self-Check: PASSED

- Summary exists on disk.
- All six task commits exist in git history.
- Focused tests, expanded task suites, and the 62-test Java 17 suite pass.
- Sibling service status before and after execution is exactly equal.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
