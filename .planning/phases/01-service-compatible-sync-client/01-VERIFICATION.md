---
phase: 01-service-compatible-sync-client
verified: 2026-08-15T07:11:26Z
status: gaps_found
score: 12/13 must-haves verified
behavior_unverified: 0
overrides_applied: 0
re_verification:
  previous_status: human_needed
  previous_score: 13/13
  gaps_closed:
    - "Parent exchange/restoration at the pin boundary is rejected by native identity validation before upload."
    - "Same-size mutation with restored modification time is rejected by two-pass byte comparison."
    - "Known started/cancelled part attempts settle before abort, including beyond the former two-second deadline."
  gaps_remaining:
    - "A part-submission rejection bypasses cancellation and settlement, allowing abort while an earlier part HTTP attempt is still active."
  regressions:
    - "Plan 01-07's exact-settlement invariant is not applied when ExecutorService.submit throws during the submission loop."
gaps:
  - truth: "File upload uses initiate/part/complete and safely aborts unfinished server uploads after terminal failure."
    status: failed
    reason: "FileSyncWorker's part-submission loop is outside the only cancellation/settlement catch. If a later uploadExecutor.submit throws RejectedExecutionException after an earlier part has started, the exception escapes uploadParts and uploadFile immediately invokes abortQuietly without cancelling or awaiting the already submitted part."
    artifacts:
      - path: "src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java"
        issue: "Lines 307-325 submit parts before the try/catch at lines 327-338; runtime submission failure bypasses cancelNewAttempts, PartSubmission.cancel, and awaitAllUninterruptibly."
      - path: "src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java"
        issue: "Tests cover active-call failure, caller interruption, and cancelled-before-start work, but no executor rejection after an earlier part becomes active."
    missing:
      - "Handle submission failure inside the same cancellation and exact-settlement protocol used for Future.get failures."
      - "Account exactly once for submissions that were created but never accepted by the executor, then await all accepted started/active work before abort."
      - "Add a deterministic regression where a later submit is rejected while an earlier part HTTP call is held active; assert abort remains uncalled until that call exits and then occurs exactly once."
---

# Phase 1: Service-Compatible Sync Client Verification Report

**Phase Goal:** The background client authenticates itself and performs robust uploads strictly against the endpoints implemented by `file-sync-service`.
**Verified:** 2026-08-15T07:11:26Z
**Status:** gaps_found
**Re-verification:** Yes — final pass after Plan 01-07

## Outcome

Automated tests are green, but the phase is not fully verified. The independent Java 17 suite passed all 69 tests and the service worktree was unchanged; direct control-flow verification found one untested terminal path that violates the exact multipart settlement/abort invariant.

## Goal Achievement

### Observable Truths

The established 13 merged roadmap/plan truths were retained. Plan 01-07's root-provenance, immutable-snapshot, and exact-settlement details were evaluated as evidence for the existing upload/recovery truths rather than increasing the denominator.

| # | Truth | Status | Evidence |
|---|---|---|---|
| 1 | Configured credentials log in, `/users/me` validates the account, and the in-memory token pair refreshes without manual replacement or secret logging. | ✓ VERIFIED | HTTPS/dev-loopback policy, in-memory generation state, refresh/re-login, redacted errors, and auth tests remain substantive and wired. |
| 2 | File upload uses initiate/part/complete and safely aborts unfinished server uploads after terminal failure. | ✗ FAILED | Known task failure/interruption paths settle correctly, but a `submit` rejection escapes before cancellation/barrier logic and reaches outer abort while an earlier part may still be active. |
| 3 | Structured service failures drive bounded retry decisions and secrets never appear in logs. | ✓ VERIFIED | Closed provider-code allowlist, generic provider text, operation-safe executor, and error/retry tests pass. |
| 4 | Local delete events never call an endpoint absent from the service contract. | ✓ VERIFIED | DELETE remains local-only; endpoint and worker absence tests pass. |
| 5 | Contract-focused tests and the complete Maven suite pass on Java 17. | ✓ VERIFIED | Independent run: 69 tests, 0 failures/errors/skips; service status before/after matched exactly. |
| 6 | Every protected worker operation uses the current authentication context, and initiate sends the configured device ID. | ✓ VERIFIED | All four lifecycle operations still route through `RemoteCallExecutor`; exact HTTP contract suite passes. |
| 7 | Startup performs no watcher, reconciliation, executor, or enqueue side effect before authenticated identity validation succeeds. | ✓ VERIFIED | Runner startup ordering and rejection tests remain green. |
| 8 | Shutdown closes intake, interrupts work, waits a bounded interval for cleanup, and logs out only afterward. | ✓ VERIFIED | Runner retains auth for the configured 67-second transport/cleanup bound; normal, timeout, interrupt, and in-flight ordering tests pass. |
| 9 | One definite authentication failure refreshes and replays once without a refresh loop. | ✓ VERIFIED | Generation-aware executor/auth tests pass, including expired-refresh single-flight re-login. |
| 10 | Only idempotent part operations retry transient failures; lost initiate/complete responses are single-attempt `UNKNOWN`, and abort is best-effort single-attempt cleanup. | ✓ VERIFIED | Operation-safety modes and ambiguity tests remain green; active retry attempts are tracked when execution reaches the accepted-submission path. |
| 11 | Zero-byte files become `UNSUPPORTED` before initiate and produce no HTTP request. | ✓ VERIFIED | Snapshot size gates service traffic; zero-byte test passes. |
| 12 | Successful upload responses project checksum, remote status, object key, server relative path, warning, and synced timestamp into the matching manifest entry. | ✓ VERIFIED | Manifest/entity transitions remain wired and persistence tests pass. |
| 13 | Client behavior exposes only approved headless-agent endpoints and excludes register, arbitrary-user, remote delete/list/download, and WebSocket operations. | ✓ VERIFIED | `FileServiceClient` still declares exactly login, refresh, logout, current-user, initiate, part, complete, and abort. |

**Score:** 12/13 must-haves verified (0 present-but-behavior-unverified).

### Plan 01-07 Closure Checks

| Invariant | Source evidence | Behavioral evidence | Status |
|---|---|---|---|
| Parent swap/restoration cannot upload external bytes | `RootConfinedSnapshotService` hard-links first, validates current real parent/root, and requires native same-file identity with matching available file keys/store. | `parentSwapBetweenPinAndValidationNeverUploadsExternalBytes` passed. | ✓ VERIFIED |
| Wire size/checksum/parts come only from immutable accepted bytes | Two full reads of the private pin must match; returned parts are deep-copied; worker uses snapshot metadata/bytes without re-reading the source path for the request. | `stableSourceProducesImmutableSnapshotAndCleansPin` and `stableSourceUploadsOnlyAcceptedSnapshot` passed in the focused/full suite. | ✓ VERIFIED |
| Same-size mutation with restored time cannot be accepted | Two-pass byte equality detects content change even when size/time are restored. | `sameSizeMutationWithRestoredTimestampNeverProducesSnapshot` passed across all three attempts. | ✓ VERIFIED |
| Abort never overtakes active part work and queued cancellation settles once | Accepted submissions use QUEUED/STARTED/SETTLED state plus active-attempt tracking. | Three named active/queued/interruption regressions passed. | ⚠️ PARTIAL — executor submission rejection bypasses this protocol. |
| Java 17 suite passes without modifying service | Verifier captured exact porcelain output around one full run. | 69/69 passed; comparison returned `True`. | ✓ VERIFIED |

### Required Artifacts

| Artifact | Exists | Substantive | Wired | Status |
|---|---:|---:|---:|---|
| `RootConfinedSnapshotService.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| `FileSyncWorker.java` | ✓ | ✓ | ⚠️ | ✗ FAILED EDGE PATH |
| `SyncApplicationRunner.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| Authentication/config/client DTO artifacts | ✓ | ✓ | ✓ | ✓ VERIFIED |
| Error decoder/typed exception/remote executor | ✓ | ✓ | ✓ | ✓ VERIFIED |
| Manifest/entity/status artifacts | ✓ | ✓ | ✓ | ✓ VERIFIED |
| Snapshot/worker/runner/auth/error/manifest/contract tests | ✓ | ✓ | ✓ | ⚠️ Missing submission-rejection regression |

### Key Link Verification

| From | To | Via | Status | Details |
|---|---|---|---|---|
| `FileSyncWorker` | `RootConfinedSnapshotService` | one immutable snapshot supplies all wire metadata/bytes | ✓ WIRED | `snapshotService.capture` result is used for size, checksum, path/name/type, and cloned parts. |
| `RootConfinedSnapshotService` | configured root/private pin | hard-link, post-pin real-parent and native identity proof | ✓ WIRED | Parent-swap and same-size mutation tests exercise real filesystem behavior. |
| `FileSyncWorker` | `FileServiceClient` | active-attempt tracker before abort eligibility | ⚠️ PARTIAL | Accepted tasks settle correctly; `submit` rejection occurs before the catch that starts cancellation/settlement. |
| `FileSyncWorker` | `ManifestService` | initiated/completing/completed/unknown/failed transitions | ✓ WIRED | Remote-state and local-projection failure scopes remain disjoint. |
| `AuthenticationService` | config/client | origin validation and generation-aware auth lifecycle | ✓ WIRED | Auth tests and application context pass. |
| `SyncApplicationRunner` | auth/watcher/worker | startup and logout-last shutdown ordering | ✓ WIRED | Runner suite passes with transport-aligned timeout. |
| `FileServiceClient` | error decoder/executor | safe typed failures and bounded recovery | ✓ WIRED | Error and exact-attempt suites pass. |
| `ManifestService` | `SyncEntry` | transactional durable projection | ✓ WIRED | Tests assert real entity fields/transitions. |

### Data-Flow Trace

No rendered UI exists. Upload data flows from the real pinned filesystem identity into two byte accumulators, then a defensively copied immutable snapshot, then the worker's initiate/part/complete requests and transactional manifest projection. The submission-rejection gap is a control-flow bypass, not hollow data wiring.

## Behavioral Verification

### Full Suite

| Command | Maven time | Result | Status |
|---|---:|---|---|
| JDK 17 `./mvnw.cmd test` | 22.791 s | 69 run, 0 failures, 0 errors, 0 skipped; `BUILD SUCCESS` | ✓ PASS |

### Focused Checks

| Behavior | Selection | Result | Status |
|---|---|---|---|
| Root-pinned immutable snapshot regressions | `RootConfinedSnapshotServiceTests` | Passed | ✓ PASS |
| Active/queued/interrupted multipart settlement | Three Plan 01-07 named `FileSyncWorkerTests` | Passed | ✓ PASS |
| Previous UPLD-02 manifest boundaries | Initiation and completion projection failure tests | Passed | ✓ PASS |
| Abort-before-logout and 67-second shutdown bound | Two named `SyncApplicationRunnerTests` | Passed | ✓ PASS |

No test exists for `RejectedExecutionException` during the part submission loop. The green suite therefore does not exercise the failed control-flow path.

### Probe Execution

No phase-declared probe or deferred human-check block exists.

## Requirements Coverage

| Requirement | Source Plan(s) | Status | Evidence |
|---|---|---|---|
| AUTH-01 | 01-01, 01-06 | ✓ SATISFIED | Configured secure-origin login and secret-safe diagnostics. |
| AUTH-02 | 01-01, 01-03, 01-06 | ✓ SATISFIED | In-memory refresh/replay and expired-refresh single-flight re-login. |
| AUTH-03 | 01-01, 01-02 | ✓ SATISFIED | Best-effort logout after bounded runner cleanup. |
| AUTH-04 | 01-02, 01-06 | ✓ SATISFIED | `/users/me` gates startup and replacement session publication. |
| UPLD-01 | 01-04, 01-06, 01-07 | ✓ SATISFIED | Exact multipart fields/bytes come from a root-confined immutable snapshot; zero-byte/unsafe/unstable inputs make no request. |
| UPLD-02 | 01-04, 01-06, 01-07 | ✗ BLOCKED | Submission rejection can cause abort before an already active part HTTP attempt settles. |
| UPLD-03 | 01-05, 01-06 | ✓ SATISFIED | Provider outcomes project truthfully across normal and manifest-failure boundaries. |
| ERR-01 | 01-03, 01-06 | ✓ SATISFIED | Typed safe error categories and closed provider text/code surfaces. |
| ERR-02 | 01-03, 01-04, 01-06, 01-07 | ✓ SATISFIED | Normal accepted operations retain bounded safe retry/ambiguity behavior; the rejection issue is cleanup ordering tracked under UPLD-02. |
| SYNC-01 | 01-05 | ✓ SATISFIED | Deletion remains local `PENDING_DELETE`; no delete mapping/call exists. |
| TEST-01 | 01-01 through 01-07 | ✓ SATISFIED | Approved endpoint/error/absence and extensive adversarial lifecycle coverage exists; one missing rejection case is listed as the UPLD-02 gap. |
| TEST-02 | 01-02, 01-05 through 01-07 | ✓ SATISFIED | Existing behavior and full 69-test Java 17 suite pass with identical service status. |

Eleven of 12 requirements are satisfied. All 12 are claimed by plans; none is orphaned.

## Anti-Patterns and Disconfirmation

| Finding | Severity | Assessment |
|---|---|---|
| Part submission loop precedes the only failure barrier | 🛑 Blocker | A runtime executor rejection bypasses cancellation and exact settlement, so the suite's covered failure paths are not exhaustive. |
| Empty `FileSyncWorker.rescanDirectory` | ℹ️ Info | Remote reconciliation is explicitly deferred to RSYN-01 because the service exposes no list/delta endpoint. |
| Contract tests use local servers/mocks | Human check | They prove wire shape and local invariants but not deployed TLS/account/storage integration. |

No `TODO`, `FIXME`, `XXX`, or `TBD` debt marker, missing endpoint artifact, static bearer token, unsupported remote delete call, or unapproved Feign method was found.

## Human Verification Still Required After Gap Closure

### Real service integration smoke test

**Test:** Configure a real HTTPS `file-sync-service` account and storage backend, start the client, upload a non-empty file, inspect remote state and local manifest, then stop gracefully.

**Expected:** Login and `/users/me` succeed; exactly one multipart lifecycle completes; manifest metadata matches the service response; cleanup completes before logout.

**Why human:** In-process servers and mocks cannot validate deployed TLS, credentials, storage, or cross-process behavior.

This human check does not hide the automated gap: `gaps_found` takes precedence. After the submission-rejection path is fixed and re-verified, the expected automated result is 13/13 with overall `human_needed` until this smoke test is completed.

## Gaps Summary

One automated blocker remains. Make part submission atomic with the same exact-settlement protocol as accepted task failures: on a rejected later submission, cancel/settle all accepted and never-accepted submissions exactly once, wait for active attempts to reach zero, then call abort once while preserving the rejection as primary. Add the deterministic regression described in frontmatter.

---

_Verified: 2026-08-15T07:11:26Z_
_Verifier: the agent (gsd-verifier)_
