---
phase: 01-service-compatible-sync-client
reviewed: 2026-08-15T06:38:30Z
depth: deep
diff_base: 3ff4d6a
reviewed_head: 1552506c0d2756927c95ac4ece186d1820a0ba24
files_reviewed: 13
files_reviewed_list:
  - src/main/java/com/example/file_sync_client/config/FileServiceProperties.java
  - src/main/java/com/example/file_sync_client/entity/SyncEntry.java
  - src/main/java/com/example/file_sync_client/file_service/AuthenticationService.java
  - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
  - src/main/java/com/example/file_sync_client/file_service/error/FileServiceErrorDecoder.java
  - src/main/java/com/example/file_sync_client/file_service/error/ServiceApiException.java
  - src/main/java/com/example/file_sync_client/manifest/ManifestService.java
  - src/main/resources/application.properties
  - src/test/java/com/example/file_sync_client/file_service/AuthFlowContractTests.java
  - src/test/java/com/example/file_sync_client/file_service/AuthenticationServiceTests.java
  - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
  - src/test/java/com/example/file_sync_client/file_service/error/ErrorHandlingContractTests.java
  - src/test/java/com/example/file_sync_client/manifest/ManifestServiceTests.java
findings:
  critical: 1
  warning: 2
  info: 0
  total: 3
status: issues_found
---

# Phase 1: Code Re-review Report

**Reviewed:** 2026-08-15T06:38:30Z
**Depth:** deep
**Files Reviewed:** 13
**Status:** issues_found

## Summary

Plan 01-06 closes CR-01, CR-03, CR-04, WR-02, and WR-03. The full Java 17 Maven suite passes (62 tests, 0 failures), and the sibling service worktree retained its pre-existing status. CR-02 and WR-04 are only partially mitigated because validation is still path-based rather than bound to the opened object, and WR-01 remains after the two-second settlement deadline. No source files were changed by this review.

## Closure Matrix

| Prior finding | Result | Evidence |
|---|---|---|
| CR-01 | CLOSED | `AuthenticationService.validateServiceOrigin()` runs before credentials are read or login is called; HTTPS is required except exact loopback HTTP under `dev`. |
| CR-02 | OPEN | Real-parent and no-follow checks reject an already-present link, but the parent/path can still be exchanged between validation and open. |
| CR-03 | CLOSED | Initiation projection failure aborts the known ID; a durable COMPLETING/UNKNOWN marker precedes complete; confirmed completion projection failure is outside abort/FAILED scopes. |
| CR-04 | CLOSED | Provider messages are discarded and provider codes are reduced to a closed allowlist or `HTTP_<status>` before reaching exception/log surfaces. |
| WR-01 | OPEN | Cancellation suppresses later retries and waits up to two seconds, but cleanup proceeds when that deadline expires even if a part call remains active. |
| WR-02 | CLOSED | `SyncEntry.refresh()` centrally clears all file-only local and remote metadata before selecting FILE/DIRECTORY status. |
| WR-03 | CLOSED | Refresh-token expiry is evaluated with skew and triggers one lock-serialized login plus `/users/me` validation before atomic session replacement. |
| WR-04 | OPEN | One handle supplies bytes/size/checksum and ordinary metadata drift is detected, but path attributes do not prove that the opened handle was immutable or remained the same object. |

## Narrative Findings (AI reviewer)

### Critical Issues

#### CR-02 — BLOCKER: Root confinement is still vulnerable to a path-component TOCTOU swap

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:464-508`
**Test gap:** `E:/Java/file_sync_client/src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java:255-278`

**Issue:** `captureSnapshotAttempt` resolves `realParent`, then separately reads attributes and opens `normalizedPath`. `LinkOption.NOFOLLOW_LINKS` applies to the final component; it does not pin or prevent traversal through a parent directory that is exchanged after line 472. An attacker controlling the watched tree can pass the real-parent check, replace a parent with a junction/symlink to an external directory for the channel open, and restore it before the post-read path attribute check. The bytes then come from outside the configured root while both `before` and `after` describe the restored in-root path. The regression test creates an external directory link before the call; despite its name, it never performs a swap during the validation/open window, so it cannot prove TOCTOU closure.

**Fix:** Traverse from a pinned real root using `SecureDirectoryStream` and open each relative component with no-follow semantics, then obtain identity/attributes from the opened object where the provider supports it. On platforms without secure directory handles, copy into a client-owned staging directory only after an OS-level root-confined open (or fail closed for untrusted mutable roots). Add a deterministic hook/latch test that exchanges a parent after validation but before open and asserts that no external bytes reach initiation.

### Warnings

#### WR-01 — WARNING: The settlement deadline still permits abort to race a live part request

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:307-408`

**Issue:** On failure, siblings are cancelled and `awaitSettlement` waits only 2,000 ms. At the deadline it returns unconditionally, after which `uploadFile` calls `abortQuietly`. A Feign request may ignore interruption and is configured with a 60-second read timeout, so it can remain active for roughly another 58 seconds and write a part after abort. Also, futures cancelled before their callables start never execute the `finally` block at lines 320-322, leaving the latch permanently nonzero and forcing the deadline path for uploads with queued parts. The test releases its held request after 200 ms and therefore covers only the success side of the barrier, not deadline expiry.

**Fix:** Count cancelled-before-start futures as settled and distinguish queued work from remote calls that actually entered the client. Do not issue abort while an entered remote call is active; either wait through the Feign call's bounded network timeout, actively close/cancel the underlying HTTP exchange, or defer cleanup to a reconciliation job after all active-call counters reach zero. Add a test that holds a part beyond `PART_SETTLEMENT_TIMEOUT_MILLIS` and proves cleanup cannot overtake it.

#### WR-04 — WARNING: Attribute comparison does not guarantee an immutable file snapshot

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:477-508`
**Test gap:** `E:/Java/file_sync_client/src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java:280-304`

**Issue:** The channel pins file identity after open and all transmitted fields are derived from the bytes read, which is an improvement. However, `before` and `after` attributes are read from the path, not from the open handle, and the channel does not make file contents immutable. An in-place writer can alter same-sized regions while the read is in progress and restore the original mtime; providers with null `fileKey` or coarse timestamp precision make this easier to miss. The current test mutates only after capture via `SnapshotObserver`, always changing size/mtime, so it does not exercise an in-read same-size mutation or restored metadata. A mixed byte stream that never represented one stable file version can still be accepted.

**Fix:** Create an immutable client-owned staging snapshot and validate/calculate bytes from that artifact, or use platform locking/snapshot facilities and attributes obtained from the same open object. At minimum treat a null file key as unverifiable, compare additional change-time/version metadata where available, and add a coordinated same-size in-place mutation test whose timestamp is restored before validation.

---

_Re-reviewed: 2026-08-15T06:38:30Z_
_Reviewer: generic-agent workaround (gsd-code-reviewer role)_
_Depth: deep_
