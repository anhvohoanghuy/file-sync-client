---
phase: 01-service-compatible-sync-client
plan: 01
subsystem: auth
tags: [spring-boot, openfeign, jwt, refresh-rotation, contract-testing]
requires: []
provides:
  - Configured login with in-memory access and refresh token ownership
  - Proactive single-flight refresh and best-effort logout
  - Dynamic authorization headers for all protected FileSyncWorker calls
affects: [01-02, 01-03, 01-04, 01-05, authentication, uploads]
actuals:
  tokens: 10592
  tasks: 2
  commits: 5
tech-stack:
  added: []
  patterns:
    - In-memory token session behind AuthenticationService
    - Real Feign contract tests against JDK HttpServer
key-files:
  created:
    - src/main/java/com/example/file_sync_client/file_service/AuthenticationService.java
    - src/main/java/com/example/file_sync_client/file_service/dto/AuthContracts.java
    - src/test/java/com/example/file_sync_client/file_service/AuthenticationServiceTests.java
    - src/test/java/com/example/file_sync_client/file_service/AuthFlowContractTests.java
  modified:
    - src/main/java/com/example/file_sync_client/config/FileServiceProperties.java
    - src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java
    - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
    - src/main/resources/application.properties
    - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
key-decisions:
  - "Refresh transitions are serialized and replace the complete server-returned token pair atomically."
  - "Logout is remote best-effort but local token clearing is unconditional and idempotent."
  - "Credential and token DTO string representations redact secret-bearing values."
patterns-established:
  - "Protected call pattern: obtain a fresh header from AuthenticationService immediately before each Feign invocation."
  - "Auth contract pattern: use absolute Feign routes and verify exact JSON over an in-process HTTP server."
requirements-completed: [AUTH-01, AUTH-02, AUTH-03, TEST-01]
coverage:
  - id: D1
    description: "Configured credentials log in through the real Feign path and validate the current user without observable secrets."
    requirement: AUTH-01
    verification:
      - kind: integration
        ref: "AuthFlowContractTests#logsInAndValidatesCurrentUser"
        status: pass
    human_judgment: false
  - id: D2
    description: "Access tokens proactively refresh once per generation and rotated refresh tokens are used for logout."
    requirement: AUTH-02
    verification:
      - kind: unit
        ref: "AuthenticationServiceTests"
        status: pass
      - kind: integration
        ref: "AuthFlowContractTests#refreshAndLogoutUseExactRoutesAndBodies"
        status: pass
    human_judgment: false
  - id: D3
    description: "Every existing protected worker call obtains its bearer header from AuthenticationService."
    requirement: TEST-01
    verification:
      - kind: unit
        ref: "FileSyncWorkerTests"
        status: pass
    human_judgment: false
duration: 8min
completed: 2026-08-15
status: complete
---

# Phase 1 Plan 1: Authentication Session Foundation Summary

**Configured login now crosses Spring configuration, Feign, JSON, and current-user validation before exposing a redacted in-memory session with single-flight refresh rotation.**

## Performance

- **Duration:** 8 min
- **Started:** 2026-08-15T05:03:19Z
- **Completed:** 2026-08-15T05:11:00Z
- **Tasks:** 2
- **Files modified:** 9 production/test files

## Accomplishments

- Added exact login, refresh, logout, and `/users/me` DTO and Feign contracts verified over real HTTP.
- Added thread-safe in-memory session ownership with deterministic expiry skew, complete token-pair rotation, and best-effort revocation.
- Removed the static authorization accessor and migrated initiate, part, complete, abort, and temporary delete calls to dynamic session headers.
- Redacted credentials and tokens from configuration/DTO string output and safe failure logging.

## Task Commits

Each TDD task was committed through RED and GREEN gates:

1. **Task 1 RED: Auth HTTP tracer** - `97775f2` (test)
2. **Task 1 GREEN: Configured authentication session** - `d74a700` (feat)
3. **Task 2 RED: Refresh and worker auth tests** - `2f37d22` (test)
4. **Task 2 GREEN: Refresh, logout, and worker migration** - `e548721` (feat)
5. **Deviation fix: Runtime credential bindings** - `2f10a0b` (fix)

## Files Created/Modified

- `src/main/java/com/example/file_sync_client/file_service/AuthenticationService.java` - Owns login, identity validation, refresh, header access, and logout.
- `src/main/java/com/example/file_sync_client/file_service/dto/AuthContracts.java` - Mirrors upstream auth/current-user DTO fields with secret-safe string output.
- `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` - Declares absolute auth, user, and upload routes.
- `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java` - Binds username/password/device configuration without static authorization.
- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` - Obtains current session authorization for each protected call.
- `src/main/resources/application.properties` - Exposes external username/password environment bindings.
- `src/test/java/com/example/file_sync_client/file_service/AuthFlowContractTests.java` - Proves exact auth routes, bodies, headers, JSON, and redaction through Feign.
- `src/test/java/com/example/file_sync_client/file_service/AuthenticationServiceTests.java` - Covers expiry boundaries, concurrent refresh, rotation, and logout cleanup.
- `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java` - Verifies worker header delegation across protected calls.

## Decisions Made

- Refresh is synchronized only around the state transition and uses a double-check so callers waiting on the same expiring generation reuse the replacement.
- The service-returned token type is authoritative when constructing the authorization header.
- Remote logout failure is logged without its exception payload, then token state is cleared in `finally`.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 3 - Blocking] Preserved constructor binding while temporarily retaining compatibility**
- **Found during:** Task 1 GREEN
- **Issue:** Adding a compatibility constructor caused Spring Boot to attempt JavaBean binding and fail because the immutable configuration record has no default constructor.
- **Fix:** Marked the canonical record constructor with `@ConstructorBinding`.
- **Files modified:** `FileServiceProperties.java`
- **Verification:** Auth Feign tracer loaded the Spring context and passed.
- **Committed in:** `d74a700`

**2. [Rule 1 - Bug] Removed the stale runtime static-authorization binding**
- **Found during:** Overall verification after Task 2
- **Issue:** `application.properties` still advertised `FILE_SERVICE_AUTHORIZATION` after its accessor and consumers were removed.
- **Fix:** Replaced it with `FILE_SERVICE_USERNAME` and `FILE_SERVICE_PASSWORD` bindings.
- **Files modified:** `application.properties`
- **Verification:** The full plan test selection passed after the configuration change.
- **Committed in:** `2f10a0b`

---

**Total deviations:** 2 auto-fixed (1 blocking, 1 bug)
**Impact on plan:** Both fixes were required to keep immutable configuration bindable and runtime credential setup consistent; no feature scope was added.

## Issues Encountered

- The project uses Spring Boot 4/Jackson 3 package names, so the HTTP contract test compares exact wire bytes rather than importing the obsolete Jackson 2 `ObjectMapper` package.

## Known Stubs

- `FileSyncWorker.java:304` retains the pre-existing `rescanDirectory` no-op. Remote-to-local synchronization is explicitly out of scope because the service exposes no reconciliation endpoint; it does not block this plan.

## Verification

- `mvnw.cmd -Dtest=AuthenticationServiceTests,AuthFlowContractTests,FileSyncWorkerTests test` on JDK 17: **PASS** (11 tests).
- Upstream `E:/Java/file-sync-service` status after execution exactly matched its dirty pre-execution snapshot; no service file was modified.
- No production reference to `FileServiceProperties.authorization()` remains.

## User Setup Required

Provide `FILE_SERVICE_USERNAME` and `FILE_SERVICE_PASSWORD` through the process environment or external Spring configuration when running the client. No credential value belongs in Git.

## Next Phase Readiness

- The authenticated session abstraction is ready for startup/shutdown wiring in Plan 01-02.
- Later error handling can call the explicit refresh operation for bounded 401 recovery without exposing tokens to workers.

## Self-Check: PASSED

- All created production/test artifacts and this summary exist.
- All five task/deviation commits resolve in Git history.
- The upstream service worktree remains unchanged.

---
*Phase: 01-service-compatible-sync-client*
*Completed: 2026-08-15*
