---
phase: 01-service-compatible-sync-client
plan: 03
subsystem: api-error-recovery
tags: [openfeign, jackson, authentication, retry, security, tdd]
requires:
  - phase: 01-service-compatible-sync-client
    plan: 01
    provides: In-memory token session with serialized refresh rotation
  - phase: 01-service-compatible-sync-client
    plan: 02
    provides: Authenticated runtime lifecycle and bounded shutdown window
provides:
  - Safe typed decoding of service ApiErrorResponse failures
  - Generation-aware one-time authentication refresh and replay
  - Operation-safety-aware transient retry with UNKNOWN ambiguity metadata
affects: [01-04, 01-05, authentication, uploads, error-handling]
actuals:
  tokens: 10655
  tasks: 2
  commits: 4
tech-stack:
  added: []
  patterns:
    - Feign-local ErrorDecoder with disabled implicit retries
    - Explicit operation safety mode at the remote-call boundary
key-files:
  created:
    - src/main/java/com/example/file_sync_client/file_service/client/FileServiceFeignConfiguration.java
    - src/main/java/com/example/file_sync_client/file_service/error/ServiceApiException.java
    - src/main/java/com/example/file_sync_client/file_service/error/FileServiceErrorDecoder.java
    - src/main/java/com/example/file_sync_client/file_service/error/RemoteCallExecutor.java
    - src/test/java/com/example/file_sync_client/file_service/error/ErrorHandlingContractTests.java
    - src/test/java/com/example/file_sync_client/file_service/error/RemoteCallExecutorTests.java
  modified:
    - src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java
    - src/main/java/com/example/file_sync_client/file_service/AuthenticationService.java
    - src/test/java/com/example/file_sync_client/file_service/AuthenticationServiceTests.java
key-decisions:
  - "HTTP status remains authoritative for failure taxonomy; provider codes only narrow whether a 403 may refresh authentication."
  - "Feign implicit retry is disabled so RemoteCallExecutor is the single bounded replay policy."
  - "Non-idempotent transport loss is surfaced as UNKNOWN, while definite HTTP failures retain their typed terminal exception."
patterns-established:
  - "Error decoding: read only bounded known JSON fields, sanitize/cap safe text, and never copy headers or raw bodies into failures."
  - "Recovery: one generation-aware auth replay, three total idempotent attempts, and one best-effort cleanup attempt."
requirements-completed: [AUTH-02, ERR-01, ERR-02, TEST-01]
coverage:
  - id: D1
    description: "Structured provider failures retain safe status, code, message, and deterministic category metadata."
    requirement: ERR-01
    verification:
      - kind: integration
        ref: "ErrorHandlingContractTests"
        status: pass
    human_judgment: false
  - id: D2
    description: "Authentication rejection refreshes by token generation and replays at most once, including narrowed 403 handling."
    requirement: AUTH-02
    verification:
      - kind: unit
        ref: "RemoteCallExecutorTests"
        status: pass
      - kind: unit
        ref: "AuthenticationServiceTests#staleAuthenticationFailureReusesAlreadyAdvancedGeneration"
        status: pass
    human_judgment: false
  - id: D3
    description: "Only idempotent transient calls retry to a strict three-attempt ceiling; non-idempotent transport loss remains UNKNOWN."
    requirement: ERR-02
    verification:
      - kind: unit
        ref: "RemoteCallExecutorTests"
        status: pass
    human_judgment: false
duration: 10min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 3: Safe Service Error Recovery Summary

**Provider errors now become secret-safe typed failures, and every replay is constrained by authentication generation and operation idempotency.**

## Performance

- **Duration:** 10 min
- **Started:** 2026-08-15T05:26:00Z
- **Completed:** 2026-08-15T05:36:00Z
- **Tasks:** 2
- **Files modified:** 9 production/test files

## Accomplishments

- Added real-HTTP coverage for 401, 403, 400, 409, 404, 429, 500, empty, malformed, and secret-like provider responses.
- Added a bounded decoder that preserves known `code`/`message` fields while sanitizing secrets and refusing to expose raw bodies or request headers.
- Added single-flight generation-aware authentication recovery and a single replay ceiling.
- Added explicit idempotent, non-idempotent, and best-effort cleanup modes with deterministic attempt counts, interrupt preservation, and UNKNOWN transport ambiguity.

## Task Commits

Each TDD task was committed through RED and GREEN gates:

1. **Task 1 RED: Structured error HTTP tracer** - `05486d9` (test)
2. **Task 1 GREEN: Safe ApiErrorResponse decoding** - `02181d4` (feat)
3. **Task 2 RED: Bounded recovery policy tests** - `d4b862e` (test)
4. **Task 2 GREEN: Generation and operation-safety recovery** - `9974dce` (feat)

## Files Created/Modified

- `FileServiceFeignConfiguration.java` - Installs the typed decoder and disables Feign's implicit retryer.
- `ServiceApiException.java` - Carries immutable safe status, provider code/message, and failure category.
- `FileServiceErrorDecoder.java` - Reads bounded known JSON fields and redacts untrusted secret-like content.
- `RemoteCallExecutor.java` - Applies one auth replay, bounded idempotent retries, cleanup single-attempt behavior, and UNKNOWN transport outcomes.
- `AuthenticationService.java` - Exposes immutable authorization generations and stale-failure-aware refresh.
- `ErrorHandlingContractTests.java` - Exercises the decoder through a real Feign proxy and in-process HTTP server.
- `RemoteCallExecutorTests.java` - Proves exact counts, categories, safety modes, Feign/I/O failures, and interruption.
- `AuthenticationServiceTests.java` - Proves stale callers reuse an already advanced generation.

## Decisions Made

- HTTP status is authoritative for broad classification; only a small allowlist of authentication provider codes permits refresh after HTTP 403.
- Feign's retryer is explicitly disabled so no retry can occur outside `RemoteCallExecutor`.
- Authentication replay shares the strict three-total-attempt ceiling and is unavailable to best-effort cleanup, which always makes one attempt.
- Non-idempotent transport loss becomes `Outcome.UNKNOWN`; definite HTTP errors remain the original typed exception.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

- Context7 was unavailable in this runtime; no package was installed, and the already-resolved local OpenFeign/Jackson APIs were compile- and contract-tested directly.

## Known Stubs

None in files created or modified by this plan.

## Verification

- `.\mvnw.cmd '-Dtest=ErrorHandlingContractTests,RemoteCallExecutorTests' test` on JDK 17: **PASS** (13 tests).
- `.\mvnw.cmd test` on JDK 17: **PASS** (34 tests).
- No service repository file was modified; its pre-existing dirty worktree remains unchanged.
- `.codex/` remains untracked and unstaged.

## User Setup Required

None beyond the credentials established in Plan 01-01.

## Next Phase Readiness

- Plan 01-04 can route initiate, part, complete, and abort through the explicit safety modes.
- UNKNOWN outcomes are available for persistence when initiate or complete loses a response.

## Self-Check: PASSED

- All production/test artifacts exist and all four task commits resolve in Git history.
- Selected and full Java 17 verification passed.
- The service worktree remains read-only and `.codex/` was not staged.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
