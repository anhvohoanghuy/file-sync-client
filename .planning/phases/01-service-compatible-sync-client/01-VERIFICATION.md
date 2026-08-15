---
phase: 01-service-compatible-sync-client
verified: 2026-08-15T07:26:00Z
status: human_needed
score: 13/13 must-haves verified
behavior_unverified: 0
overrides_applied: 0
re_verification:
  previous_status: gaps_found
  previous_score: 12/13
  gaps_closed:
    - "Submit-time executor rejection now cancels and exactly settles accepted, rejected, and never-submitted parts before abort."
  gaps_remaining: []
  regressions: []
human_verification:
  - test: "Run the client against a real HTTPS file-sync-service account and storage backend; upload a non-empty file, inspect remote and manifest state, then stop gracefully."
    expected: "Login and /users/me succeed; one initiate/part/complete lifecycle finishes; manifest metadata matches the service response; cleanup finishes before logout."
    why_human: "Local HTTP servers and mocks cannot establish deployed TLS, credential, storage-provider, or cross-process behavior."
---

# Phase 1: Service-Compatible Sync Client Verification Report

**Phase Goal:** The background client authenticates itself and performs robust uploads strictly against the endpoints implemented by `file-sync-service`.
**Verified:** 2026-08-15T07:26:00Z
**Status:** human_needed
**Re-verification:** Yes — after Plan 01-08 submit-rejection gap closure

## Outcome

All 13 automated truths and all 12 requirements are verified. The prior UPLD-02 blocker is closed: a later executor rejection cannot let abort overtake an accepted active part request. The focused regression passed, the complete Java 17 suite passed 71/71, and the sibling service worktree's exact porcelain status was unchanged. One real-service smoke test remains human-only.

## Goal Achievement

### Observable Truths

The established 13 merged roadmap/plan truths are retained; Plan 01-08 supplies closure evidence for the existing upload/recovery truth rather than changing the denominator.

| # | Truth | Status | Evidence |
|---|---|---|---|
| 1 | Configured credentials log in, `/users/me` validates the account, and the in-memory token pair refreshes without manual replacement or secret logging. | ✓ VERIFIED | Auth lifecycle, origin validation, refresh/re-login, redaction, and contract tests pass in the full suite. |
| 2 | File upload uses initiate/part/complete and safely aborts unfinished server uploads after terminal failure. | ✓ VERIFIED | `uploadParts` pre-accounts every `PartSubmission`; submit-time `RuntimeException` enters `cancelAndAwait`; the accepted-first/rejected-later and stopped-executor tests pass. |
| 3 | Structured service failures drive bounded retry decisions and secrets never appear in logs. | ✓ VERIFIED | Typed decoder, closed provider-code surface, operation-safe executor, and error/retry tests pass. |
| 4 | Local delete events never call an endpoint absent from the service contract. | ✓ VERIFIED | Delete remains local-only and endpoint-absence tests pass. |
| 5 | Contract-focused tests and the complete Maven suite pass on Java 17. | ✓ VERIFIED | Independent JDK 17 run: 71 tests, 0 failures/errors/skips; `BUILD SUCCESS`. |
| 6 | Every protected worker operation uses the current authentication context, and initiate sends the configured device ID. | ✓ VERIFIED | Initiate, part, complete, and abort remain routed through `RemoteCallExecutor`; HTTP contract tests pass. |
| 7 | Startup performs no watcher, reconciliation, executor, or enqueue side effect before authenticated identity validation succeeds. | ✓ VERIFIED | Runner ordering and rejected-identity tests pass. |
| 8 | Shutdown closes intake, interrupts work, waits a bounded interval for cleanup, and logs out only afterward. | ✓ VERIFIED | Normal, timeout, interruption, in-flight abort-before-logout, and intake-linearization tests pass. |
| 9 | One definite authentication failure refreshes and replays once without a refresh loop. | ✓ VERIFIED | Generation-aware refresh/replay and expired-refresh single-flight re-login tests pass. |
| 10 | Only idempotent part operations retry transient failures; lost initiate/complete responses are single-attempt `UNKNOWN`, and abort is best-effort single-attempt cleanup. | ✓ VERIFIED | Operation-safety and exact-attempt tests pass, including active part retry tracking. |
| 11 | Zero-byte files become `UNSUPPORTED` before initiate and produce no HTTP request. | ✓ VERIFIED | Snapshot size gate and no-remote-call regression pass. |
| 12 | Successful upload responses project checksum, remote status, object key, server relative path, warning, and synced timestamp into the matching manifest entry. | ✓ VERIFIED | Manifest lifecycle and projection-boundary tests pass. |
| 13 | Client behavior exposes only approved headless-agent endpoints and excludes register, arbitrary-user, remote delete/list/download, and WebSocket operations. | ✓ VERIFIED | `FileServiceClient` declares exactly login, refresh, logout, current-user, initiate, part, complete, and abort; endpoint-surface tests pass. |

**Score:** 13/13 must-haves verified (0 present-but-behavior-unverified).

### Plan 01-08 Gap Closure

| Invariant | Actual implementation | Behavioral evidence | Status |
|---|---|---|---|
| Submit rejection cannot overtake an accepted active part | All planned submissions are created before submit. A submit-time runtime failure invokes `cancelAndAwait`, which first closes new attempts, then cancels/settles all submissions, then waits uninterruptibly for wrappers and active remote attempts. | `submitRejectionWaitsForAcceptedActivePartBeforeAbort` passed independently. It holds part 1's interruption-ignoring HTTP call active, rejects part 2, observes no abort until release, then verifies one abort, original rejection identity, and restored interruption. | ✓ VERIFIED |
| Rejected and never-submitted states cannot strand settlement | `PartSubmission.cancel()` atomically moves each still-queued state to `SETTLED` and decrements the pre-sized latch once; started wrappers own their single decrement in `finally`. | The accepted-first rejection test terminates after the barrier; `executorShutdownBeforeFirstSubmitSettlesWithoutPartTraffic` proves first-submit rejection settles locally with zero part traffic and one abort. | ✓ VERIFIED |
| Previous accepted/queued/interrupted cleanup remains intact | Future failures and submit failures share `cancelAndAwait`; the active-attempt tracker remains unchanged. | Full suite includes the active-past-deadline, cancelled-before-start, and interrupted-caller settlement tests. | ✓ VERIFIED |
| Primary failure and caller interruption survive cleanup | The submit failure is rethrown unchanged after uninterruptible settlement; the barrier restores interrupt status. | Focused regression asserts the same `RejectedExecutionException` is the root cause and the caller remains interrupted. | ✓ VERIFIED |

### Required Artifacts

| Artifact | Exists | Substantive | Wired | Status |
|---|---:|---:|---:|---|
| `FileSyncWorker.java` | ✓ | ✓ | ✓ | ✓ VERIFIED — submit and Future failures share exact settlement before the outer single-abort path. |
| `FileSyncWorkerTests.java` | ✓ | ✓ | ✓ | ✓ VERIFIED — deterministic submit-rejection and stopped-executor coverage is executed by Surefire. |
| `RootConfinedSnapshotService.java` | ✓ | ✓ | ✓ | ✓ VERIFIED — real pinned identity and immutable accepted bytes feed upload. |
| `SyncApplicationRunner.java` | ✓ | ✓ | ✓ | ✓ VERIFIED — identity-gated startup and bounded logout-last shutdown. |
| Authentication/config/client DTO artifacts | ✓ | ✓ | ✓ | ✓ VERIFIED |
| Error decoder/typed exception/remote executor | ✓ | ✓ | ✓ | ✓ VERIFIED |
| Manifest/entity/status artifacts | ✓ | ✓ | ✓ | ✓ VERIFIED |

### Key Links

| From | To | Via | Status | Details |
|---|---|---|---|---|
| `FileSyncWorker.uploadParts` | `PartSettlement.awaitAllUninterruptibly` | submit-time and Future failure paths call shared `cancelAndAwait` | ✓ WIRED | Rejection cannot escape to outer abort until wrappers and active calls settle. |
| `PartSubmission` | `PartSettlement` | QUEUED/STARTED/SETTLED ownership | ✓ WIRED | CAS assigns exactly one wrapper-settlement owner. |
| `FileSyncWorker` | `RootConfinedSnapshotService` | one immutable snapshot supplies metadata and bytes | ✓ WIRED | No source re-read occurs while constructing remote requests. |
| `FileSyncWorker` | `FileServiceClient` | operation-aware authenticated executor | ✓ WIRED | All four upload lifecycle operations use the current authorization context. |
| `FileSyncWorker` | `ManifestService` | initiated/completing/completed/unknown/failed transitions | ✓ WIRED | Remote outcome and local projection failures retain distinct semantics. |
| `AuthenticationService` | config/client | secure origin plus generation-aware session lifecycle | ✓ WIRED | Authentication tests pass. |
| `SyncApplicationRunner` | auth/watcher/worker | identity gate and logout-last shutdown | ✓ WIRED | Runner tests pass. |

### Data-Flow Trace

No rendered UI exists. Real bytes flow from a root-confined, identity-validated, two-read immutable snapshot into initiate metadata and part bodies; server completion fields flow transactionally into the matching manifest entry. Plan 01-08 changes only control-flow settlement around that already verified data path.

## Behavioral Verification

### Focused Spot-Check

| Behavior | Command | Result | Status |
|---|---|---|---|
| Accepted-first/rejected-later plus stopped-before-first-submit settlement | JDK 17 `mvnw.cmd -Dtest=FileSyncWorkerTests#submitRejectionWaitsForAcceptedActivePartBeforeAbort+executorShutdownBeforeFirstSubmitSettlesWithoutPartTraffic test` | 2 run, 0 failures/errors/skips; `BUILD SUCCESS` | ✓ PASS |

### Full Suite

| Command | Maven time | Result | Service status | Status |
|---|---:|---|---|---|
| JDK 17 `mvnw.cmd test` | 24.511 s | 71 run, 0 failures, 0 errors, 0 skipped; `BUILD SUCCESS` | Exact before/after porcelain sequence equal (`True`) | ✓ PASS |

The service baseline remained: modified `.gitignore`, `SecurityConfig.java`, and `application.properties`; untracked `.codex/` and `client/`. Verification introduced no service change.

### Probe Execution

No phase plan declares a probe or deferred `<human-check>` block.

## Requirements Coverage

| Requirement | Status | Evidence |
|---|---|---|
| AUTH-01 | ✓ SATISFIED | Secure configured login and secret-safe diagnostics. |
| AUTH-02 | ✓ SATISFIED | In-memory refresh/replay and expired-refresh single-flight re-login. |
| AUTH-03 | ✓ SATISFIED | Best-effort logout after bounded cleanup. |
| AUTH-04 | ✓ SATISFIED | `/users/me` gates startup and replacement session publication. |
| UPLD-01 | ✓ SATISFIED | Exact initiate/part/complete wire lifecycle from an immutable safe snapshot; zero-byte/no-HTTP behavior. |
| UPLD-02 | ✓ SATISFIED | Terminal failures after confirmed initiation abort once, including submit rejection only after active accepted part work settles. |
| UPLD-03 | ✓ SATISFIED | Provider outcomes and completion metadata project truthfully. |
| ERR-01 | ✓ SATISFIED | Typed safe error categories and sanitized provider surfaces. |
| ERR-02 | ✓ SATISFIED | Bounded operation-safe retries and ambiguity rules; rejection cleanup is exact and interruption-preserving. |
| SYNC-01 | ✓ SATISFIED | Deletion remains local `PENDING_DELETE`; no remote delete exists. |
| TEST-01 | ✓ SATISFIED | Exact approved endpoints, error/absence checks, and adversarial lifecycle coverage pass. |
| TEST-02 | ✓ SATISFIED | All 71 tests pass on Java 17 with identical service status. |

All 12 requirements are satisfied and claimed by phase plans; none is orphaned.

## Anti-Patterns and Disconfirmation

| Check | Result | Assessment |
|---|---|---|
| Submit-time unchecked path | Closed | `RuntimeException` from `submit`, including `RejectedExecutionException`, enters shared cancellation and exact settlement. |
| Misleading test risk | Addressed | The rejection fixture waits until the accepted part is active before rejecting the later submit and models transport that ignores cancellation. |
| Unsubmitted-state ownership | Addressed in code | Pre-accounting plus QUEUED→SETTLED CAS prevents stranded or double latch decrements; first-submit shutdown exercises the all-unstarted boundary. |
| Debt/stub markers in production/test sources | None found | No `TODO`, `FIXME`, `XXX`, `TBD`, `HACK`, or placeholder marker was found. |
| Empty `FileSyncWorker.rescanDirectory` | Info | Remote reconciliation is explicitly outside this phase because the service exposes no list/delta endpoint. |
| Contract tests use local servers/mocks | Human check | They cannot establish deployed TLS/account/storage integration. |

No automated blocker, missing artifact, broken key link, unsupported endpoint call, or regression remains.

## Human Verification Required

### Real service integration smoke test

**Test:** Configure a real HTTPS `file-sync-service` account and storage backend, start the client, upload a non-empty file, inspect remote state and the local manifest, then stop gracefully.

**Expected:** Login and `/users/me` succeed; one initiate/part/complete lifecycle finishes; manifest metadata matches the service response; cleanup finishes before logout.

**Why human:** In-process servers and mocks cannot validate deployed TLS, real credentials, provider storage, or cross-process behavior.

## Gaps Summary

No automated gaps remain. Status is `human_needed` solely for the real-service smoke test.

---

_Verified: 2026-08-15T07:26:00Z_
_Verifier: the agent (gsd-verifier)_
