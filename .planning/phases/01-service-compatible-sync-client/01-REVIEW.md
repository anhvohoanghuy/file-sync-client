---
phase: 01-service-compatible-sync-client
reviewed: 2026-08-15T06:06:55Z
depth: deep
diff_base: d0535f6
reviewed_head: be37c20b2242d4152f15271156adf3d1a1d95bd8
files_reviewed: 23
files_reviewed_list:
  - src/main/java/com/example/file_sync_client/SyncApplicationRunner.java
  - src/main/java/com/example/file_sync_client/config/FileServiceProperties.java
  - src/main/java/com/example/file_sync_client/entity/SyncEntry.java
  - src/main/java/com/example/file_sync_client/entity/SyncStatus.java
  - src/main/java/com/example/file_sync_client/file_service/AuthenticationService.java
  - src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java
  - src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java
  - src/main/java/com/example/file_sync_client/file_service/client/FileServiceFeignConfiguration.java
  - src/main/java/com/example/file_sync_client/file_service/dto/AuthContracts.java
  - src/main/java/com/example/file_sync_client/file_service/error/FileServiceErrorDecoder.java
  - src/main/java/com/example/file_sync_client/file_service/error/RemoteCallExecutor.java
  - src/main/java/com/example/file_sync_client/file_service/error/ServiceApiException.java
  - src/main/java/com/example/file_sync_client/manifest/ManifestService.java
  - src/main/resources/application.properties
  - src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java
  - src/test/java/com/example/file_sync_client/SyncApplicationRunnerTests.java
  - src/test/java/com/example/file_sync_client/file_service/AuthFlowContractTests.java
  - src/test/java/com/example/file_sync_client/file_service/AuthenticationServiceTests.java
  - src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java
  - src/test/java/com/example/file_sync_client/file_service/UploadLifecycleContractTests.java
  - src/test/java/com/example/file_sync_client/file_service/error/ErrorHandlingContractTests.java
  - src/test/java/com/example/file_sync_client/file_service/error/RemoteCallExecutorTests.java
  - src/test/java/com/example/file_sync_client/manifest/ManifestServiceTests.java
findings:
  critical: 4
  warning: 4
  info: 0
  total: 8
status: issues_found
---

# Phase 1: Code Review Report

**Reviewed:** 2026-08-15T06:06:55Z  
**Depth:** deep  
**Files Reviewed:** 23  
**Status:** issues_found

## Summary

The complete phase diff was reviewed across authentication, Feign error handling, retry control, multipart orchestration, lifecycle shutdown, manifest persistence, and contract/unit tests. The implementation has four ship-blocking security/data-consistency defects and four robustness warnings. Passing tests do not cover the remote-success/local-persistence-failure seams, symlink swap, bare-token error reflection, or concurrent abort race described below.

## Narrative Findings (AI reviewer)

### Critical Issues

#### CR-01 — BLOCKER: Credentials and bearer tokens can be sent over plaintext HTTP

**File:** `E:/Java/file_sync_client/src/main/resources/application.properties:8`  
**Related call chain:** `AuthenticationService.startSession()` → `FileServiceClient.login()` / protected Feign methods

**Issue:** The newly added login flow sends the configured username/password, then access and refresh tokens, to a URL whose default scheme is plain `http`. Nothing rejects a non-loopback `http://` override. A production or LAN configuration can therefore disclose the password and tokens to network observers. This is an authentication-secret disclosure and must be fixed before shipping.

**Fix:** Validate `file-service.url` during startup. Require `https` for every non-loopback host, and allow plaintext localhost only behind an explicit development profile. Prefer an HTTPS default/documented deployment URL and fail closed on invalid schemes.

#### CR-02 — BLOCKER: A symlink swap can upload a file outside every configured sync root

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:136`  
**Related lines:** `332-337`

**Issue:** The watcher/manifest may reject a symlink when the event is recorded, but the queued path can be replaced before worker execution. `Files.size`, `Files.isRegularFile`, and `Files.newInputStream` all follow symbolic links by default. An attacker able to modify a watched directory can swap the path to a link targeting any readable file, and the worker will upload that external file using valid credentials. The lexical `relativePath` root check does not constrain the opened file target.

**Fix:** Open the file with no-follow semantics and bind validation to the opened object. At minimum reject `Files.isSymbolicLink(path)`, resolve and compare the real parent/root, and use `Files.newByteChannel(path, READ, LinkOption.NOFOLLOW_LINKS)`. For strong TOCTOU protection, use `SecureDirectoryStream`/file identity checks and verify attributes before and after reading.

#### CR-03 — BLOCKER: Local manifest failures after remote success create orphaned or duplicate uploads

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:145-160`  
**Related lines:** `167-199`

**Issue:** Remote and local state transitions are coupled inside broad catch blocks without compensating for which side effect already succeeded. If initiation succeeds and `markUploadInitiated` fails, the catch calls another manifest write and exits without aborting the known remote upload, leaving an orphaned session. If completion succeeds and `markUploadCompleted` fails, the outer runtime catch attempts to abort an already completed upload, marks the local entry `FAILED`, and allows startup reconciliation to upload the same file again. The service explicitly rejects abort for completed uploads, so this path can produce a remote duplicate/conflict while the manifest claims failure.

**Fix:** Separate remote-call failures from manifest-persistence failures. After a successful initiate, retain the upload ID and best-effort abort if initiation metadata cannot be persisted. After a successful complete, never downgrade to `FAILED` or abort; persist a distinct durable reconciliation-required/UNKNOWN state with the completion response, or use an outbox/job record written before the remote transition so recovery can finish the local projection idempotently.

#### CR-04 — BLOCKER: Untrusted provider text can still place live tokens into exceptions and logs

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/error/FileServiceErrorDecoder.java:75-102`  
**Related file:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/error/ServiceApiException.java:23-29`

**Issue:** The decoder copies provider-controlled `code` and `message` into `ServiceApiException`. Redaction only catches configured username/password and labeled patterns such as `Bearer ...` or `refreshToken=...`. A compromised or misconfigured provider can return a bare access/refresh token as the message, or a UUID-like token as `code`; that value is then included verbatim in exception text and may be logged. The remote error body is explicitly an untrusted boundary, so heuristic labels do not establish the claimed no-token-leak guarantee.

**Fix:** Do not include arbitrary provider messages in throwable text. Use a generic local message and retain only allowlisted service error codes. If provider detail must remain observable, route it through a central redactor that knows the active access and refresh token values and test bare-token values in both `code` and `message` positions.

### Warnings

#### WR-01 — WARNING: Cancellation does not finish part requests before abort begins

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:265-273`  
**Related lines:** `193-195`, `311-324`

**Issue:** When one parallel part fails, `Future.cancel(true)` is issued and control immediately reaches `abortQuietly`. Cancellation is only a request; a blocking Feign call may ignore interruption or may already be writing remotely. Abort can therefore race still-running part uploads, leaving late parts or inconsistent cleanup depending on service timing. Existing tests cover a single part and do not exercise this race.

**Fix:** After cancellation, join every part future to a bounded deadline before aborting, or introduce a per-upload cancellation barrier that prevents new retries and waits for all in-flight calls to settle. Add a multi-part latch test where one request fails while another remains in flight and assert abort occurs after the latter exits.

#### WR-02 — WARNING: File-to-directory transitions retain stale remote file metadata

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/entity/SyncEntry.java:100-118`

**Issue:** `refresh` clears `fileUploadId`, remote object/path/status/warning, checksum, and sync time only when the new entry type is `FILE`. If a tracked file is replaced by a directory at the same relative path, the `else` branch marks it `SYNCED` but preserves all remote file metadata. The manifest then presents a directory as linked to the previous remote object.

**Fix:** Clear all file-only fields whenever the entry type changes to `DIRECTORY` as well, then mark the directory synced. Add a regression test covering FILE → DIRECTORY replacement with populated upload metadata.

#### WR-03 — WARNING: Refresh-token expiry is stored but never enforced or recovered

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/AuthenticationService.java:184-190`  
**Related lines:** `210-256`

**Issue:** `refreshExpiresAt` is calculated, copied between session generations, and never read. Once the refresh token expires, the next access-token refresh simply calls `/auth/refresh`, wraps the failure, and leaves the unattended client unable to recover even though username/password credentials are still configured.

**Fix:** Check refresh expiry before attempting refresh and re-establish the session through login/current-user validation, with the same single-flight generation guard. Alternatively clear the session and expose a deterministic re-login path to the runner. Add boundary and concurrent-expiry tests.

#### WR-04 — WARNING: A changing file can produce a non-atomic mixed upload snapshot

**File:** `E:/Java/file_sync_client/src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:136-142`  
**Related line:** `217`

**Issue:** File size is read before buffering, the file is then read in chunks, and size is read again when building the initiation request. No file identity, size, or modification timestamp is checked across those operations. A concurrent writer can make the uploaded bytes represent a mixed version that never existed atomically, while the initiation metadata may describe a different version.

**Fix:** Upload from a stable snapshot (temporary copy or immutable file handle) and derive size/checksum/parts from that same snapshot. If copying is undesirable, capture file key/size/mtime before reading, re-check after reading, and discard/requeue when any value changes.

---

_Reviewed: 2026-08-15T06:06:55Z_  
_Reviewer: generic-agent workaround (gsd-code-reviewer role)_  
_Depth: deep_
