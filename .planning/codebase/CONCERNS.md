# Codebase Concerns

**Analysis Date:** 2026-08-15

## Tech Debt

**Manifest state is not connected to transfer outcomes:**
- Issue: `SyncEntry` supports `markSynced`, `markFailed`, and delete state transitions, but `FileSyncWorker` never loads or updates a manifest entry after upload or delete.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`, `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`
- Impact: Successfully uploaded files remain `PENDING`, failed files are not marked `FAILED`, and deleted rows remain `PENDING_DELETE`. Every startup reconciliation can resend already-completed work indefinitely.
- Fix approach: Give queued work a stable manifest entry/root identifier, update the row transactionally after each terminal API result, and remove or tombstone a row after confirmed remote deletion. Preserve retry metadata separately from filesystem metadata.

**Transfer queue has no durable job model:**
- Issue: The queue contains only an event type and path; it has no persisted attempt count, observed file version, next-attempt time, or idempotency key.
- Files: `src/main/java/com/example/file_sync_client/Dto/FileChangeMessage.java`, `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java`, `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`
- Impact: Restart loses queued events, transient failures disappear after logging, repeated watcher events create redundant uploads, and an event can act on a different file version than the one recorded by the manifest.
- Fix approach: Persist transfer jobs in SQLite with a unique key per root/path/version, claim jobs atomically, record retry/backoff state, and recover unfinished jobs at startup.

**Remote namespace does not identify the sync root:**
- Issue: Requests send only `deviceId` plus a path relative to whichever configured root is deepest. No root identifier or root namespace is sent.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/file_service/dto/UploadRequest.java`, `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`
- Impact: Two configured roots containing the same relative path collide in the service namespace. The service may assign a suffixed path, breaking future update/delete correspondence.
- Fix approach: Define a stable server-visible root ID or root alias in the endpoint contract and include it in initiation, reconciliation, and deletion identity.

**Static authentication configuration:**
- Issue: The client expects a ready-to-use authorization value and has no login, refresh, expiry, or secure token-storage flow.
- Files: `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`, `src/main/resources/application.properties`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/presentation/AuthController.java`
- Impact: Expired access tokens stop all sync until manual reconfiguration, and a token placed in the tracked properties file becomes an at-rest secret exposure risk.
- Fix approach: Keep secrets out of tracked configuration, inject them through a protected runtime source, and implement service login/refresh integration with redacted logging and explicit 401 handling.

## Known Bugs

**Remote delete calls an endpoint the service does not expose:**
- Symptoms: Every delete reaches the retry limit and is logged as a failed sync operation; the remote file remains present.
- Files: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`
- Trigger: Delete any previously uploaded local file. The client sends `DELETE /files`, while the service controller only exposes multipart operations below `/files/uploads` and has no delete mapping.
- Workaround: None in the client. Add and agree on a server deletion endpoint before enabling delete processing, then contract-test it against the real service.

**Empty files cannot complete:**
- Symptoms: An empty file initiates an upload with zero parts, then completion fails because the service requires a non-empty `partNumbers` list; the client aborts the session.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`
- Trigger: Create or modify a zero-byte regular file in a configured root.
- Workaround: None. Define a zero-byte contract (direct completion with no parts or a dedicated endpoint) and add an end-to-end test.

**Directory deletion does not delete remote descendants promptly:**
- Symptoms: Removing a non-empty directory marks only its directory manifest row and emits no remote delete messages for contained files.
- Files: `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`
- Trigger: Delete or rename a directory tree after it has been synced. A parent-directory watch event does not reliably provide one delete event per descendant.
- Workaround: Restarting the client or a successful full reconciliation discovers missing descendants, but remote deletion still depends on the missing server endpoint.

**Successful work is uploaded again on startup:**
- Symptoms: Unchanged files can generate `CREATE` events on every startup because their rows remain `PENDING`; `PENDING_DELETE` files also generate repeated delete messages during every reconciliation.
- Files: `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`
- Trigger: Complete any upload or delete, stop the client, and start it again with the same SQLite manifest.
- Workaround: None that preserves manifest history. Transfer outcomes must update manifest state.

**Server-assigned path changes are ignored:**
- Symptoms: When initiation returns a different `relativePath` and warning, upload completes at that server-assigned path but the local manifest continues to address the original path.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/file_service/dto/UploadInitiationResponse.java`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`
- Trigger: Initiate content that the service considers a duplicate at the same device/path.
- Workaround: None. Treat the returned relative path as authoritative and persist remote identity, or change the service contract to idempotently update the original location.

**Startup has a reconciliation-to-watcher race window:**
- Symptoms: Files changed after the initial scan but before recursive watcher registration can remain stale without any event.
- Files: `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`
- Trigger: Modify a file while a large root is being scanned during application startup.
- Workaround: Restart or force another reconciliation. Register watchers before scanning and perform a second reconciliation after registration.

**No configured root silently produces a non-working client:**
- Symptoms: The application logs that it started with zero roots and performs no synchronization.
- Files: `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`, `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`, `src/main/resources/application.properties`
- Trigger: Start with no `sync.roots` configuration.
- Workaround: Supply `sync.roots` externally. Add startup validation that fails with a clear message when the list is empty.

## Security Considerations

**Lexical root check permits a symlink-swap file disclosure:**
- Risk: A path can be verified by the manifest as a regular in-root file, then replaced with a symlink before the worker opens it. The worker follows links and checks only normalized path text, so it can upload any readable file outside the sync root.
- Files: `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`
- Current mitigation: Manifest discovery ignores paths that are symbolic links at scan/event time and the worker requires the lexical path to start with a configured root.
- Recommendations: Open with no-follow semantics where supported, compare a real-path/root identity immediately before reading, capture file identity/attributes with the job, and reject files whose identity changes during upload.

**Authorization can be transmitted over plaintext HTTP:**
- Risk: The default service URL uses HTTP while every API request includes the authorization header.
- Files: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, `src/main/resources/application.properties`
- Current mitigation: A URL can be overridden by configuration; no transport enforcement is implemented.
- Recommendations: Require HTTPS outside an explicit local-development profile, validate the URI at startup, and avoid logging Feign headers or configuration values.

**Tracked configuration includes the authorization setting:**
- Risk: Storing an access token directly in the tracked properties file can leak it through Git history, diagnostics, or backups.
- Files: `src/main/resources/application.properties`, `.gitignore`
- Current mitigation: Not detected in code; the file is tracked and the property record accepts the configured string unchanged.
- Recommendations: Keep only an environment-variable placeholder in the tracked file, rotate any previously committed real token, and store runtime credentials using OS-protected facilities.

**Unvalidated remote path/name input:**
- Risk: The client sends relative directories and filenames derived directly from local filesystem names. Correct traversal and separator validation is delegated entirely to the service.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/file_service/dto/UploadRequest.java`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`
- Current mitigation: The client normalizes the local path and requires a configured-root prefix before deriving the relative path.
- Recommendations: Enforce a shared path grammar, reject control characters and ambiguous separators on both sides, and contract-test Windows-specific names and Unicode normalization.

## Performance Bottlenecks

**Whole-file buffering multiplies memory use:**
- Problem: Every file is fully materialized as a list of byte arrays before hashing or uploading; four upload tasks retain part arrays concurrently.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`
- Cause: `splitFile` reads every 20 MiB part into memory, `checksum` runs only after all parts are retained, and `CopyOnWriteArrayList` copies its backing array on each append despite single-threaded construction.
- Improvement path: Hash and upload using bounded streaming buffers, use an ordinary list when buffering is unavoidable, and cap concurrent in-flight bytes rather than only thread count.

**Full reconciliation holds a database transaction during filesystem traversal:**
- Problem: Scanning a large tree performs `Files.walk`, metadata reads, and many individual repository saves inside one transaction.
- Files: `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/repo/SyncEntryRepository.java`
- Cause: `reconcileConfiguredRoots` and nested `reconcileRoot` work are transaction-bound, and changes are saved one row at a time.
- Improvement path: Separate filesystem snapshotting from short database transactions, batch reads/writes, and page existing entries for large roots.

**Single serial event consumer blocks all paths:**
- Problem: One worker processes the queue and waits for every multipart upload to finish before handling the next create, modify, or delete event.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`
- Cause: Part uploads are parallel, but file-level work is synchronous in the sole worker loop.
- Improvement path: Use a bounded file-job executor with per-path ordering/coalescing and global byte/network limits; prioritize deletes and newer versions safely.

**Root lookup scans the entire root table for each event:**
- Problem: Every watcher event executes `findAll()` and filters roots in memory.
- Files: `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/repo/SyncRootRepository.java`
- Cause: There is no cached normalized-root index or targeted repository query.
- Improvement path: Build an immutable longest-prefix index from configured roots and refresh it only when configuration changes.

## Fragile Areas

**Watcher overflow and queue saturation:**
- Files: `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`, `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java`
- Why fragile: The worker queue is capped at 10,000 and uses non-blocking `offer`; rejected work is only logged. Overflow dispatch also enqueues a redundant `RESCAN_DIRECTORY` message whose worker handler is empty while doing synchronous reconciliation on the watcher thread.
- Safe modification: Make reconciliation a durable/coalesced job, prevent the watcher thread from doing full scans, and recover queue rejection by scheduling one root-level reconciliation.
- Test coverage: No tests exercise `OVERFLOW`, queue-full behavior, concurrent modify debouncing, invalid watch keys, or watcher shutdown.

**Files changing during multipart upload:**
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`
- Why fragile: Size, checksum, and part bytes are observed before initiation, but the file can change or disappear between event creation and reading. Multiple queued events for the same path can upload stale versions out of order.
- Safe modification: Snapshot stable identity/size/mtime, read one consistent snapshot where the platform permits, verify attributes after reading, and discard superseded jobs before completion.
- Test coverage: No test mutates, truncates, renames, or deletes a file during split/upload, and no test checks out-of-order events.

**Retry and shutdown semantics:**
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`
- Why fragile: Part and delete retries are immediate with no backoff or failure classification; initiation/completion are not retried; cancelled HTTP calls may continue; shutdown does not await executor termination.
- Safe modification: Classify status codes, add capped exponential backoff with jitter, make endpoint operations idempotent, and implement an ordered graceful-shutdown protocol with time limits.
- Test coverage: Only repeated part/delete exceptions are covered; initiation, completion, timeout, interruption, partial success, abort failure, and shutdown races are untested.

**Client/service contract maintained by duplicated DTOs:**
- Files: `src/main/java/com/example/file_sync_client/file_service/dto/`, `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`
- Why fragile: The client manually duplicates paths, headers, DTO fields, enums, and behavior. Its HTTP integration test uses a permissive fake server, so a nonexistent delete endpoint still passes.
- Safe modification: Publish an OpenAPI contract from the service, generate or validate the client against it, and run provider/consumer contract tests against the actual controller.
- Test coverage: No test boots or targets `file-sync-service`; endpoint availability, validation, security behavior, and enum drift are not detected.

## Scaling Limits

**In-memory event backlog:**
- Current capacity: 10,000 queued `FileChangeMessage` instances; rejected events are not persisted.
- Limit: Bursts larger than the queue or a prolonged service outage lose changes, while startup reconciliation also holds all generated messages in a list before enqueueing.
- Scaling path: Persist/coalesce jobs, apply backpressure, expose queue/rejection metrics, and stream reconciliation output rather than accumulating it.

**File and part concurrency:**
- Current capacity: One active file upload at a time with four part-upload threads and 20 MiB maximum part size.
- Limit: Large files can consume approximately the entire file size in heap, plus HTTP serialization copies, while many small files remain serialized behind one active file.
- Scaling path: Bound memory by bytes, stream parts, allow controlled cross-file concurrency, and make limits externally configurable.

**Watch registration:**
- Current capacity: One OS watch key per directory and no documented or tested upper bound.
- Limit: Very large directory trees can exhaust platform watch resources; inaccessible directories can abort initial registration.
- Scaling path: Track registration failures, expose counts/health, use periodic reconciliation as a correctness fallback, and document supported tree limits per OS.

## Dependencies at Risk

**Unverified Java toolchain:**
- Risk: The Maven wrapper cannot run because `JAVA_HOME` is not defined correctly in the current environment.
- Impact: Tests and compilation cannot currently verify endpoint changes or generated plans in this workspace.
- Migration plan: Install/configure a supported JDK matching `<java.version>17</java.version>`, then run `./mvnw test` in CI and locally before implementation.

**SQLite with long transactional scans:**
- Risk: A single local SQLite database is appropriate for one client process, but long reconciliation transactions and accidental multiple client instances can cause lock contention.
- Impact: Manifest updates can fail or block while watcher events continue arriving.
- Migration plan: Enforce a single-process lock, shorten/batch transactions, configure/test busy timeouts and WAL deliberately, and add concurrent access tests before considering another store.

## Missing Critical Features

**Service-compatible delete operation:**
- Problem: The client depends on deletion, but `file-sync-service` has no corresponding controller endpoint or application operation.
- Blocks: Correct propagation of local deletes and cleanup of `PENDING_DELETE` manifest rows.

**Durable reconciliation and recovery:**
- Problem: There is no periodic reconciliation schedule, persistent retry queue, or recovery of interrupted multipart sessions.
- Blocks: Eventual consistency after watcher loss, crashes, offline periods, queue overflow, or transient API failures.

**Remote identity and conflict policy:**
- Problem: The client does not persist `fileUploadId`, returned `relativePath`, object identity, server checksum/status, or a defined overwrite/conflict decision.
- Blocks: Reliable updates, idempotency, root disambiguation, server-assigned path handling, and two-sided reconciliation.

**Configuration validation and credential lifecycle:**
- Problem: Empty authorization and an empty roots list are accepted; token acquisition/refresh is absent.
- Blocks: Fail-fast startup, unattended operation, and safe production authentication.

**Operational visibility:**
- Problem: Only logs report queue drops and sync failures; no health state, metrics, job inspection, retry status, or dead-letter workflow is present.
- Blocks: Operators cannot reliably determine whether local and remote state agree.

## Test Coverage Gaps

**Real service endpoint contract:**
- What's not tested: Client calls against the actual `file-sync-service` controller, especially missing delete support, authentication failures, payload validation, service-assigned paths, and server enum changes.
- Files: `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`, `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`
- Risk: A hand-written fake returns success for APIs that do not exist in production.
- Priority: High

**Manifest state machine:**
- What's not tested: Initial/root reconciliation, changed/unchanged detection, successful/failed state updates, repeated startup behavior, delete tombstones, multiple roots, and directory-tree deletion.
- Files: `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`
- Risk: Duplicate transfers, missed deletes, stale state, and cross-root collisions can ship unnoticed.
- Priority: High

**Watcher correctness:**
- What's not tested: Recursive registration, new directory registration, overflow recovery, debounce races, queue rejection, invalid keys, filesystem exceptions, and close behavior.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`
- Risk: Lost filesystem events produce silent divergence.
- Priority: High

**File transfer edge cases:**
- What's not tested: Zero-byte end-to-end upload, changing files, path deletion during read, symlink swaps, nested roots, non-ASCII paths, completion retry/idempotency, response validation, and large-file memory bounds.
- Files: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`
- Risk: Data disclosure, corruption, duplicate remote files, and process exhaustion.
- Priority: High

**Startup and shutdown lifecycle:**
- What's not tested: The watcher-registration race, zero-root validation, executor termination, in-flight upload cancellation, and pending-job recovery after a restart.
- Files: `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`, `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`
- Risk: Lost changes and abandoned multipart uploads around routine lifecycle events.
- Priority: Medium

**Runnable build verification:**
- What's not tested: The current suite could not be executed in this environment because `JAVA_HOME` is not configured correctly.
- Files: `pom.xml`, `mvnw.cmd`
- Risk: Compilation or behavioral regressions may already exist without a local signal.
- Priority: High

---

*Concerns audit: 2026-08-15*
