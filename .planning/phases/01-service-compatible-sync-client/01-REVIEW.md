---
phase: 01-service-compatible-sync-client
reviewed: 2026-08-15T07:10:32Z
depth: deep
diff_base: b0554e2
reviewed_head: c84052bbb72ddb0d7c1d8cba1ecef95c6c426144
files_reviewed: 6
files_reviewed_list:
  - src/main/java/com/example/file_sync_client/SyncApplicationRunner.java
  - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
  - src/main/java/com/example/file_sync_client/file_service/RootConfinedSnapshotService.java
  - src/test/java/com/example/file_sync_client/SyncApplicationRunnerTests.java
  - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
  - src/test/java/com/example/file_sync_client/file_service/RootConfinedSnapshotServiceTests.java
findings:
  critical: 1
  warning: 2
  info: 0
  total: 3
status: issues_found
---

# Phase 1: Final Code Re-review Report

**Reviewed:** 2026-08-15T07:10:32Z
**Depth:** deep
**Files Reviewed:** 6
**Status:** issues_found

## Summary

The 01-07 changes materially improve snapshot provenance, immutable data ownership, queued-task settlement, and active-call ordering. The Java 17 suite passes with 69 tests and the sibling service status is unchanged. However, the three targeted findings are not fully closed under adversarial interleavings: root confinement and identity are still checked in separate path operations, two equal reads do not make a hard-linked inode immutable, and executor submission failure bypasses the settlement barrier.

## Closure Matrix

| Prior finding | Result | Evidence |
|---|---|---|
| CR-02 | OPEN | The new hard-link pin detects the tested one-time parent swap, but root containment and `isSameFile` identity are not observed atomically. |
| WR-01 | OPEN | Normal `Future.get()` failure/interruption waits correctly, but `ExecutorService.submit()` failure exits before cancellation and settlement. |
| WR-04 | OPEN | Two equal reads catch the deterministic between-pass mutation, but the source inode remains writable throughout both reads. |

## Narrative Findings (AI reviewer)

### Critical Issues

#### CR-02 — BLOCKER: Root confinement can still be swapped between containment and identity checks

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/RootConfinedSnapshotService.java:130-160`

**Issue:** `validatePinnedIdentity` first resolves the source parent and confirms it starts under `realRoot` at lines 137-140, then separately reads source attributes and invokes `Files.isSameFile(source, pin)` at lines 142-152. Those are independent path resolutions. An attacker can create the pin from an external target, restore the in-root parent long enough for the containment check, switch the parent back to the external target before `attributes(source)`/`isSameFile`, and restore it again afterward. In that interleaving, containment observes the in-root directory while identity observes the same external inode as the pin, so every check can pass and external bytes are accepted. The test at `RootConfinedSnapshotServiceTests.java:25-53` performs one swap before pin and one permanent restoration immediately after pin; it never changes the parent inside `validatePinnedIdentity`, so it does not cover this remaining TOCTOU window.

**Fix:** Bind traversal and identity to one root-relative directory handle rather than resolving `source` repeatedly. Use `SecureDirectoryStream` from the verified root to open/pin the relative entry and obtain attributes through that bound handle; fail closed where the filesystem provider cannot supply an atomic root-confined handle. Add hooks around containment and identity resolution and a test that toggles the parent between those exact operations while asserting capture fails.

### Warnings

#### WR-01 — WARNING: A rejected part submission bypasses all settlement tracking

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:301-338`

**Issue:** The submission loop is outside the `try` that performs cancellation and `awaitAllUninterruptibly`. If `uploadExecutor.submit()` throws `RejectedExecutionException` after one or more tasks were accepted—for example during concurrent bean shutdown—`uploadParts` exits immediately. `uploadFile` catches that runtime failure and calls `abortQuietly` at lines 209-215 while an already-submitted part can still be inside `fileServiceClient.uploadPart`. The new active-attempt counter is therefore not consulted on this path, leaving the original abort race intact outside the tested `Future.get()` paths.

**Fix:** Put submission and result collection under one failure scope. When any submit fails, mark every never-submitted latch slot settled, call `cancelNewAttempts`, cancel all accepted submissions, and wait for accepted wrappers plus active attempts before rethrowing the original rejection. Add an executor fixture that accepts the first part, holds it in the client, rejects the second submission, and proves abort is not called until the first part exits.

#### WR-04 — WARNING: Two-pass equality is detection, not an immutable source snapshot

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/RootConfinedSnapshotService.java:95-118`

**Issue:** A hard link pins identity but shares the same mutable inode as the watched source. `readParts(pin)` therefore reads live data twice. An adversarial writer can apply the same coordinated same-size mutations during both passes and restore the timestamp before each attribute sample; both byte arrays and all checked attributes can then match even though each pass was a mixed stream that never existed atomically. The regression test at `RootConfinedSnapshotServiceTests.java:55-78` mutates only once between complete reads, which the equality check necessarily detects, but it does not establish immutability during either read.

**Fix:** Materialize bytes from a filesystem-provided immutable point-in-time snapshot/reflink or another platform mechanism that prevents writes to the captured object, and reject capture when that guarantee is unavailable. If the supported trust model is instead limited to non-adversarial writers, document that limitation explicitly and narrow the security claim; repeated equality alone cannot prove an atomic version against an active local writer.

---

_Re-reviewed: 2026-08-15T07:10:32Z_
_Reviewer: generic-agent workaround (gsd-code-reviewer role)_
_Depth: deep_
