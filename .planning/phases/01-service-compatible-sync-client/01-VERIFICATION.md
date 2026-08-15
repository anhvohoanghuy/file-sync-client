---
phase: 01-service-compatible-sync-client
verified: 2026-08-15T06:38:43Z
status: human_needed
score: 13/13 must-haves verified
behavior_unverified: 0
overrides_applied: 0
re_verification:
  previous_status: gaps_found
  previous_score: 12/13
  gaps_closed:
    - "Confirmed initiate followed by local initiation-projection failure now aborts the known unfinished upload exactly once."
    - "Confirmed completion followed by local projection failure no longer aborts or marks the upload FAILED."
    - "A durable pre-completion marker failure aborts before the complete request is sent."
  gaps_remaining: []
  regressions: []
human_verification:
  - test: "Run the client against a real file-sync-service account and storage backend, upload a non-empty file, inspect the remote result and local manifest, then stop the client gracefully."
    expected: "Login and /users/me succeed over the permitted origin, multipart upload completes once, manifest fields match the service response, and logout occurs only after cleanup."
    why_human: "The automated contract servers and mocks cannot validate deployed credentials, TLS, storage configuration, or cross-process integration."
---

# Phase 1: Service-Compatible Sync Client Verification Report

**Phase Goal:** The background client authenticates itself and performs robust uploads strictly against the endpoints implemented by `file-sync-service`.
**Verified:** 2026-08-15T06:38:43Z
**Status:** human_needed
**Re-verification:** Yes — after Plan 01-06 gap closure

## Goal Achievement

### Observable Truths

The previous verification's 13 merged roadmap/plan truths were retained. The formerly failed upload-cleanup truth received full source, wiring, and named behavioral re-verification; previously passing truths received regression checks against the current source and 62-test suite.

| # | Truth | Status | Evidence |
|---|---|---|---|
| 1 | Configured credentials log in, `/users/me` validates the account, and the in-memory token pair refreshes without manual replacement or secret logging. | ✓ VERIFIED | `AuthenticationService` validates the origin before credentials are read, stores the session in memory, refreshes or performs identity-validated single-flight re-login, and uses generic failures. Auth unit/contract tests pass. |
| 2 | File upload uses initiate/part/complete and aborts unfinished server uploads after terminal failure. | ✓ VERIFIED | `FileSyncWorker.java:188-255` has disjoint confirmed-initiate, part, pre-completion, remote-completion, and local-projection scopes. The three Plan 01-06 boundary regressions pass. |
| 3 | Structured service failures drive bounded retry decisions and secrets never appear in logs. | ✓ VERIFIED | Decoder retains only closed-list control-flow codes and generic text; executor retry ceilings remain intact. Error and retry suites pass, including bare-token/UUID-like provider values. |
| 4 | Local delete events never call an endpoint absent from the service contract. | ✓ VERIFIED | DELETE remains local-only; worker and endpoint-surface tests still prove no delete method or remote traffic. |
| 5 | Contract-focused tests and the complete Maven suite pass on Java 17. | ✓ VERIFIED | Independent JDK 17 run: 62 tests, 0 failures, 0 errors, 0 skipped; `BUILD SUCCESS`. Service status was identical before and after. |
| 6 | Every protected worker operation uses the current authentication context, and initiate sends the configured device ID. | ✓ VERIFIED | Initiate, part, complete, and abort still route through `RemoteCallExecutor`; exact HTTP lifecycle contract tests pass. |
| 7 | Startup performs no watcher, reconciliation, executor, or enqueue side effect before authenticated identity validation succeeds. | ✓ VERIFIED | Runner startup ordering remains wired and its success/rejection tests pass; application context also loads under the HTTPS-first default. |
| 8 | Shutdown closes intake, interrupts work, waits a bounded interval for abort cleanup, and logs out only afterward. | ✓ VERIFIED | Existing runner concurrency/ordering tests pass; Plan 01-06 additionally places abort behind a bounded part-settlement barrier. |
| 9 | One definite authentication failure refreshes and replays once without a refresh loop. | ✓ VERIFIED | Executor tests cover one replay and loop prevention; expired refresh metadata now selects one synchronized login plus `/users/me` transition. |
| 10 | Only idempotent part operations retry transient failures; lost initiate/complete responses are single-attempt `UNKNOWN`, and abort is best-effort single-attempt cleanup. | ✓ VERIFIED | Operation-safety tests remain green; cancellation is checked on every part retry and completion ambiguity retains the durable `UNKNOWN` marker without abort. |
| 11 | Zero-byte files become `UNSUPPORTED` before initiate and produce no HTTP request. | ✓ VERIFIED | A root-confined stable snapshot determines zero size before any service operation; zero-byte regression passes. |
| 12 | Successful upload responses project checksum, remote status, object key, server relative path, warning, and synced timestamp into the matching manifest entry. | ✓ VERIFIED | Initiation/completing/completion transitions are wired to `SyncEntry`; normal projection and FILE-to-DIRECTORY clearing tests pass. A confirmed completion projection failure conservatively retains the pre-completion marker without a false abort/FAILED downgrade. |
| 13 | Client behavior exposes only approved headless-agent endpoints and excludes register, arbitrary-user, remote delete/list/download, and WebSocket operations. | ✓ VERIFIED | `FileServiceClient` still exposes exactly the eight approved methods; endpoint-surface contract tests pass and match the read-only service controllers. |

**Score:** 13/13 must-haves verified (0 present-but-behavior-unverified).

### Re-verification of the Previous Gap

| Previous missing behavior | Source evidence | Behavioral evidence | Result |
|---|---|---|---|
| Retain confirmed initiation ID before local projection and abort once on projection failure | ID is assigned at `FileSyncWorker.java:188` before `markUploadInitiated` at line 191; its isolated catch aborts at line 193. | `initiationProjectionFailureAbortsConfirmedUploadOnce` passes and preserves the original local exception even when abort also fails. | ✓ CLOSED |
| Never abort after confirmed remote completion merely because local projection fails | Remote complete ends before `markUploadCompleted` at line 253; that final projection catch only throws a local `IOException`. | `completionProjectionFailureNeverAbortsConfirmedCompletion` passes and asserts no abort/no FAILED transition. | ✓ CLOSED |
| Abort an unfinished upload when the durable pre-completion marker cannot be written | `markUploadCompleting` at line 216 precedes complete; its isolated catch aborts at line 218. | `preCompletionMarkerFailureAbortsWithoutCallingComplete` passes and asserts one abort/no complete. | ✓ CLOSED |

No previous gap remains and no regression was found in the 12 previously verified truths.

### Required Artifacts

| Artifact | Exists | Substantive | Wired | Status |
|---|---:|---:|---:|---|
| `AuthenticationService.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| `FileServiceProperties.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| `FileServiceClient.java` / `AuthContracts.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| `SyncApplicationRunner.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| `ServiceApiException.java` / `FileServiceErrorDecoder.java` / `RemoteCallExecutor.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| `FileSyncWorker.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| `ManifestService.java` / `SyncEntry.java` / `SyncStatus.java` | ✓ | ✓ | ✓ | ✓ VERIFIED |
| Authentication, error, runner, upload, manifest, and context tests | ✓ | ✓ | ✓ | ✓ VERIFIED |

### Key Link Verification

| From | To | Via | Status | Details |
|---|---|---|---|---|
| `AuthenticationService` | `FileServiceProperties` | URL/profile policy before authentication | ✓ WIRED | `validateServiceOrigin` runs before credential extraction or login. |
| `AuthenticationService` | `FileServiceClient` | login, current-user, refresh/re-login, logout | ✓ WIRED | Candidates are published only after identity validation; refresh-expiry transition is synchronized. |
| `SyncApplicationRunner` | authentication/watcher/worker | startup and shutdown ordering | ✓ WIRED | Ordering and concurrency suite passes. |
| `FileServiceClient` | `FileServiceErrorDecoder` | Feign configuration | ✓ WIRED | Non-success responses become safe typed exceptions. |
| `RemoteCallExecutor` | `AuthenticationService` | current generation and one refresh/replay | ✓ WIRED | Executor tests pass without replay loops. |
| `FileSyncWorker` | `RemoteCallExecutor` / `FileServiceClient` | operation-safe initiate, part, complete, abort | ✓ WIRED | Current bearer context is obtained for every protected attempt. |
| `FileSyncWorker` | `ManifestService` | initiated, completing, completed, unknown, failed transitions | ✓ WIRED | Failure scopes now track confirmed remote state without leaking or duplicating cleanup. |
| `ManifestService` | `SyncEntry` | transactional durable state transitions | ✓ WIRED | Completing and completion projections save real entity state. |

### Data-Flow Trace (Level 4)

No rendered UI artifacts exist in this background-client phase. The relevant state flow was nevertheless traced: service responses flow through `FileSyncWorker` into transactional `ManifestService` methods and real `SyncEntry` fields; tests reload/assert those fields rather than checking mocks alone.

### Service Contract Cross-Check

The read-only service exposes the three auth lifecycle routes, `/users/me`, and four `/files/uploads` lifecycle operations consumed by the client. The client contains no register, arbitrary-user, delete/list/download, or WebSocket behavior. The service worktree had pre-existing modifications and untracked files; an exact before/after status comparison around the verifier's full suite returned `True`, and no service file was written.

## Behavioral Verification

### Full Suite

| Command | Maven time | Result | Status |
|---|---:|---|---|
| JDK 17 `./mvnw.cmd test` | 18.752 s | 62 run, 0 failures, 0 errors, 0 skipped; build success | ✓ PASS |

### Behavioral Spot-Checks

| Behavior | Command/test | Result | Status |
|---|---|---|---|
| Confirmed upload state at all local manifest boundaries | Plan 01-06 focused selection containing the three `FileSyncWorkerTests` boundary methods plus the directory-transition manifest test | Passed | ✓ PASS |
| Concurrent expired-refresh callers share one identity-validated re-login generation | `AuthenticationServiceTests#concurrentExpiredRefreshCallersShareOneReloginGeneration` | Passed | ✓ PASS |
| Abort waits for sibling part settlement | `FileSyncWorkerTests#abortWaitsForAllPartTasksToSettle` | Passed | ✓ PASS |
| Bare provider tokens never reach exceptions or logs | `ErrorHandlingContractTests#bareProviderTokensNeverReachExceptionOrLogs` | Passed | ✓ PASS |

### Probe Execution

No phase-declared human-check blocks or probe scripts were found; no probe execution was required.

## Requirements Coverage

| Requirement | Source Plan(s) | Status | Evidence |
|---|---|---|---|
| AUTH-01 | 01-01, 01-06 | ✓ SATISFIED | Externally configured login, origin validation before credential use, generic failures, and secret-safety tests. |
| AUTH-02 | 01-01, 01-03, 01-06 | ✓ SATISFIED | In-memory generation-aware refresh, one auth replay, and single-flight expired-refresh re-login. |
| AUTH-03 | 01-01, 01-02 | ✓ SATISFIED | Best-effort logout clears local state only after bounded cleanup. |
| AUTH-04 | 01-02, 01-06 | ✓ SATISFIED | `/users/me` gates startup and validates each replacement login generation. |
| UPLD-01 | 01-04, 01-06 | ✓ SATISFIED | Exact multipart contract uses a single root-confined no-follow snapshot; zero-byte/unsafe/unstable paths produce no service call. |
| UPLD-02 | 01-04, 01-06 | ✓ SATISFIED | Known unfinished uploads receive one best-effort abort across remote and local-persistence terminal seams; confirmed completion is never aborted. |
| UPLD-03 | 01-05, 01-06 | ✓ SATISFIED | Server result fields project durably; conservative pre-completion state prevents a false fresh-pending interpretation after projection failure. |
| ERR-01 | 01-03, 01-06 | ✓ SATISFIED | Typed categories retain only safe allowlisted codes and generic provider text. |
| ERR-02 | 01-03, 01-04, 01-06 | ✓ SATISFIED | Bounded safe retries, cancellation-aware part attempts, one auth replay, non-idempotent ambiguity, and single-attempt cleanup. |
| SYNC-01 | 01-05 | ✓ SATISFIED | Deletion remains `PENDING_DELETE` and has no remote client operation. |
| TEST-01 | 01-01 through 01-06 | ✓ SATISFIED | Exact approved endpoint/error/absence and adversarial lifecycle coverage passes. |
| TEST-02 | 01-02, 01-05, 01-06 | ✓ SATISFIED | Watcher/manifest compatibility remains green; complete 62-test Java 17 suite passes. |

All 12 Phase 1 requirements are satisfied and claimed by at least one plan; none is orphaned.

## Anti-Patterns and Disconfirmation Pass

| Finding | Classification | Assessment |
|---|---|---|
| Empty `FileSyncWorker.rescanDirectory` hook | ℹ️ Info | Remote reconciliation remains explicitly deferred to RSYN-01 because the service has no list/delta endpoint; it does not block this phase. |
| Windows link regression may use a directory junction fallback | ℹ️ Info | The production check resolves the real parent beneath the real configured root and opens the final file with `NOFOLLOW_LINKS`; the portable fixture still exercises the root-escape boundary. |
| Contract tests use in-process servers/mocks | Human check | They prove HTTP shape and local invariants, but not deployed TLS, account, storage, or cross-process behavior. |

No `TODO`, `FIXME`, `XXX`, or `TBD` marker, missing artifact, orphaned key link, static bearer token, remote delete call, or unapproved client endpoint was found in phase-modified code. The previously uncovered manifest-persistence error paths now have named tests.

## Human Verification Required

### 1. Real service integration smoke test

**Test:** Configure a real HTTPS `file-sync-service` account and storage backend, start the client, create a non-empty file inside a configured root, inspect the completed remote upload and local manifest, then stop the client gracefully.

**Expected:** Login and `/users/me` succeed; exactly one initiate/part/complete lifecycle occurs; local checksum, remote status, object key, relative path, warning, and sync timestamp match the service response; graceful shutdown completes cleanup before logout.

**Why human:** In-process contract servers and mocks cannot validate deployed TLS, credentials, provider storage, or cross-process lifecycle behavior.

## Gaps Summary

No automated implementation gap remains. The prior UPLD-02 blocker is closed, all 13 truths and all 12 requirements have passing code/test evidence, and no regression was found. Overall status remains `human_needed` solely for the external-service smoke test required by the verifier policy.

---

_Verified: 2026-08-15T06:38:43Z_
_Verifier: the agent (gsd-verifier)_
