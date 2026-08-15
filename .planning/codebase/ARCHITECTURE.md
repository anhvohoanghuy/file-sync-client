<!-- refreshed: 2026-08-15 -->
# Architecture

**Analysis Date:** 2026-08-15

## System Overview

```text
┌──────────────────────────────────────────────────────────────────────────┐
│                        Spring Boot process                               │
├──────────────────────┬────────────────────────┬──────────────────────────┤
│ Startup orchestration│ Filesystem observation │ Local manifest           │
│ `SyncApplicationRunner`│ `FileWatcherService` │ `ManifestService`        │
└──────────┬───────────┴────────────┬───────────┴────────────┬─────────────┘
           │                        │                        │
           └──────────────┬─────────┴────────────────────────┘
                          ▼
┌──────────────────────────────────────────────────────────────────────────┐
│ Queue and synchronization worker                                         │
│ `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`│
└──────────────────────────────────┬───────────────────────────────────────┘
                                   ▼
┌──────────────────────────────────────────────────────────────────────────┐
│ OpenFeign HTTP adapter → file-sync-service multipart API                 │
│ `src/main/java/com/example/file_sync_client/file_service/client/`        │
└──────────────────────────────────┬───────────────────────────────────────┘
                                   ▼
┌──────────────────────────────────────────────────────────────────────────┐
│ Remote Spring service → database, Redis upload timeout, MinIO objects    │
│ `E:/Java/file-sync-service/src/main/java/.../file_context/`               │
└──────────────────────────────────────────────────────────────────────────┘
```

The application in `src/main/java/com/example/file_sync_client/` is a headless, long-running Spring Boot client. It scans configured local roots, persists a SQLite manifest, watches for changes, serializes change events through a bounded queue, and sends file content to the HTTP endpoints implemented by `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.

## Component Responsibilities

| Component | Responsibility | File |
|-----------|----------------|------|
| Application bootstrap | Starts Spring, configuration-property scanning, and the Feign client | `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java` |
| Startup runner | Reconciles configured roots, registers watchers, starts worker threads, and seeds initial events | `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` |
| Sync configuration | Provides the bounded `BlockingQueue<FileChangeMessage>` and JVM `WatchService` | `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java` |
| Root configuration | Holds configured filesystem roots | `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java` |
| File-service configuration | Holds authorization and device identity used by outbound calls | `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java` |
| Manifest service | Reconciles filesystem metadata with persistent `SyncRoot` and `SyncEntry` rows | `src/main/java/com/example/file_sync_client/manifest/ManifestService.java` |
| File watcher | Converts JVM watch events into manifest updates and queued work | `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java` |
| Sync worker | Consumes events, hashes and chunks files, coordinates multipart upload, retries parts/deletes, and aborts failed uploads | `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` |
| HTTP API port | Declares outbound multipart HTTP operations with OpenFeign | `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` |
| HTTP wire models | Mirror multipart request and response payloads | `src/main/java/com/example/file_sync_client/file_service/dto/` |
| Local persistence model | Represents roots, entries, entry types, and local sync status | `src/main/java/com/example/file_sync_client/entity/` |
| Persistence adapters | Provide Spring Data JPA access to the local manifest | `src/main/java/com/example/file_sync_client/repo/` |
| Remote HTTP endpoint | Authenticates the user and delegates multipart operations | `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java` |
| Remote application service | Owns upload-session state transitions and storage coordination | `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java` |

## Pattern Overview

**Overall:** Event-driven local adapter with layered persistence and an outbound HTTP gateway.

**Key Characteristics:**
- Constructor-injected Spring components under `src/main/java/com/example/file_sync_client/` separate filesystem observation, manifest persistence, queueing, and HTTP transport.
- A producer-consumer boundary, defined in `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java`, decouples filesystem event handling from network uploads.
- The external contract is isolated in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` and wire DTOs in `src/main/java/com/example/file_sync_client/file_service/dto/`.
- Local durable state is modeled independently from the remote service in `src/main/java/com/example/file_sync_client/entity/`.
- The remote service uses controller → application service → domain port → infrastructure adapter layering under `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/`.

## Layers

**Bootstrap and orchestration:**
- Purpose: Construct the Spring context and start background synchronization.
- Location: `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java` and `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`.
- Contains: The `main` entry point, Feign enablement, startup reconciliation, thread-pool startup, and shutdown.
- Depends on: `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`, and `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Used by: The Spring Boot runtime configured by `pom.xml` and `src/main/resources/application.properties`.

**Filesystem and manifest:**
- Purpose: Observe local roots and maintain a durable view of their content.
- Location: `src/main/java/com/example/file_sync_client/manifest/`, `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`, `src/main/java/com/example/file_sync_client/entity/`, and `src/main/java/com/example/file_sync_client/repo/`.
- Contains: Root validation, recursive scans, symlink exclusion, metadata comparison, watch-key registration, and JPA entities/repositories.
- Depends on: Java NIO, the local SQLite datasource configured in `src/main/resources/application.properties`, and Spring Data JPA from `pom.xml`.
- Used by: `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` and `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.

**Synchronization application logic:**
- Purpose: Translate `FileChangeMessage` events into remote upload or delete commands.
- Location: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Contains: SHA-256 calculation, 20 MiB chunking, four-thread part upload, three-attempt retry loops, upload completion, abort, and path normalization.
- Depends on: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`, and `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`.
- Used by: `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` and `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.

**Outbound HTTP adapter:**
- Purpose: Encode the remote service contract as typed Java calls.
- Location: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` with payloads in `src/main/java/com/example/file_sync_client/file_service/dto/`.
- Contains: `POST /files/uploads`, `PUT /files/uploads/{fileUploadId}/parts/{partNumber}`, `POST .../complete`, `POST .../abort`, and a client-declared `DELETE /files` operation.
- Depends on: Spring Cloud OpenFeign configured by `pom.xml` and the `file-service.*` keys in `src/main/resources/application.properties`.
- Used by: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` and integration coverage in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.

**Remote endpoint implementation:**
- Purpose: Validate authentication/request metadata and operate multipart sessions backed by persistence, Redis, and MinIO.
- Location: `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java` and `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`.
- Contains: Initiate, upload-part, complete, and abort operations; no remote HTTP delete mapping is present in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
- Depends on: Authenticated `CustomUserDetails`, `ISyncedFileDomainRepository`, `FileUploadRedisService`, and `IFileStorageService` under `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/`.
- Used by: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` for multipart operations.

## Data Flow

### Startup and Initial Reconciliation

1. `FileSyncClientApplication.main` starts the Spring context and enables `FileServiceClient` (`src/main/java/com/example/file_sync_client/FileSyncClientApplication.java:12`).
2. `SyncApplicationRunner.run` asks `ManifestService` to reconcile every configured root (`src/main/java/com/example/file_sync_client/SyncApplicationRunner.java:44`).
3. `ManifestService.reconcileConfiguredRoots` scans each root and persists `SyncRoot`/`SyncEntry` state (`src/main/java/com/example/file_sync_client/manifest/ManifestService.java:46`).
4. `SyncApplicationRunner` registers all directories, starts one worker task and one watcher task, then queues initial changes (`src/main/java/com/example/file_sync_client/SyncApplicationRunner.java:49`).

### Filesystem Event Path

1. `FileWatcherService.run` blocks on the NIO `WatchService` (`src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java:88`).
2. `FileWatcherService.processEvent` normalizes create/modify/delete events and debounces modifications for two seconds (`src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java:122`).
3. `FileWatcherService.dispatch` updates the manifest through `ManifestService` and enqueues returned file events (`src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java:158`).
4. `FileSyncWorker.run` takes one `FileChangeMessage` at a time from the bounded queue (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:64`).

### Multipart Upload: Client to Service

1. `FileSyncWorker.uploadFile` reads a regular file into parts of at most 20 MiB and computes a whole-file SHA-256 checksum (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:89`).
2. `FileSyncWorker.initiateFileUpload` sends metadata, `Authorization`, and `X-Device-Id` through `FileServiceClient.initiate` (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:114`; `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java:28`).
3. The server accepts `POST /files/uploads`, derives the user from `CustomUserDetails`, and calls `FileService.initiateMultipartUpload` (`E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java:40`; `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java:45`).
4. `FileSyncWorker.uploadParts` uploads numbered byte arrays concurrently through `PUT /files/uploads/{id}/parts/{partNumber}` (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:149`; `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java:35`).
5. The server checks a positive `Content-Length`, stores the part through `IFileStorageService`, moves the session to `UPLOADING`, and refreshes its Redis timeout (`E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java:48`; `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java:95`).
6. The client posts ordered part numbers and the checksum through `FileServiceClient.complete` (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:96`; `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java:46`).
7. The server composes parts, recomputes SHA-256, persists `COMPLETED`, removes temporary parts and the Redis timeout, and returns `UploadCompletionResponse` (`E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java:147`).
8. If any part task fails, the client cancels remaining futures and calls `POST /files/uploads/{id}/abort` (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:89`; `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java:53`).

### Delete and Rescan Paths

1. A local deletion becomes `FileChangeType.DELETE` in `ManifestService.handleFilesystemEvent` and is consumed by `FileSyncWorker.process` (`src/main/java/com/example/file_sync_client/manifest/ManifestService.java`; `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:76`).
2. `FileSyncWorker.deleteRemoteFile` calls the client-declared `DELETE /files?relativePath=...` with authorization and device id (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:255`; `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java:59`).
3. The referenced server controller exposes multipart initiation, part upload, completion, and abort only; no matching delete endpoint exists in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
4. Watch overflow enqueues `RESCAN_DIRECTORY`, but `FileSyncWorker.rescanDirectory` contains no remote reconciliation behavior (`src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java:303`).

**State Management:**
- In-memory event state lives in the bounded queue supplied by `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java` and in watcher debounce maps inside `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.
- Durable local state lives in `SyncRoot` and `SyncEntry` entities under `src/main/java/com/example/file_sync_client/entity/`, persisted through repositories under `src/main/java/com/example/file_sync_client/repo/`.
- Remote upload state is authoritative in `SyncedFile` and Redis timeout records managed by `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`.

## Key Abstractions

**FileChangeMessage:**
- Purpose: Carries a normalized change type and local `Path` across the producer-consumer boundary.
- Examples: `src/main/java/com/example/file_sync_client/Dto/FileChangeMessage.java`, `src/main/java/com/example/file_sync_client/Dto/FileChangeType.java`.
- Pattern: Immutable Java record plus enum event message.

**Local manifest:**
- Purpose: Tracks configured roots, relative paths, filesystem metadata, content hashes, and local sync status.
- Examples: `src/main/java/com/example/file_sync_client/entity/SyncRoot.java`, `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`, `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`.
- Pattern: JPA entities manipulated through a transactional domain-facing service.

**FileServiceClient:**
- Purpose: Isolates HTTP method, path, header, body, and response mapping from synchronization logic.
- Examples: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, `src/main/java/com/example/file_sync_client/file_service/dto/`.
- Pattern: Declarative OpenFeign gateway.

**Multipart session:**
- Purpose: Coordinates initiation, numbered part transfer, completion verification, and abort using a server-generated UUID.
- Examples: `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`.
- Pattern: Stateful remote workflow with compensating abort on client-side failure.

## Entry Points

**JVM process:**
- Location: `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java`.
- Triggers: Running the packaged Spring Boot application or Maven `spring-boot:run` from `pom.xml`.
- Responsibilities: Bootstraps component scanning, configuration properties, JPA, and the Feign adapter.

**Application runner:**
- Location: `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`.
- Triggers: Spring invokes `ApplicationRunner.run` after context initialization.
- Responsibilities: Performs startup reconciliation and starts the worker/watcher threads.

**Filesystem watcher:**
- Location: `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.
- Triggers: The executor in `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`.
- Responsibilities: Receives operating-system filesystem events and dispatches manifest/queue work.

**Outbound HTTP API:**
- Location: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- Triggers: Calls from `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Responsibilities: Sends authenticated multipart requests to the base URL configured in `src/main/resources/application.properties`.

## Architectural Constraints

- **Threading:** A two-thread executor in `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` runs the watcher and queue consumer; a four-thread executor in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` uploads parts; a single scheduled executor in `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java` debounces modifications.
- **Backpressure:** `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java` caps the queue at 10,000 events and `FileSyncWorker.enqueue` drops new work with a warning when full.
- **Memory:** `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` materializes every 20 MiB part of a file before transfer; file size therefore directly affects heap usage.
- **Global state:** `src/main/java/com/example/file_sync_client/exception/GlobalExceptionHandler.java` replaces the JVM-wide default uncaught-exception handler and restores it at shutdown.
- **Transaction boundary:** Recursive scans in `src/main/java/com/example/file_sync_client/manifest/ManifestService.java` execute inside Spring transactions while walking the filesystem and saving entries.
- **Authentication:** Every remote multipart call declared in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` must carry an authorization header accepted by the server security context used in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
- **Contract coupling:** Client DTOs in `src/main/java/com/example/file_sync_client/file_service/dto/` must remain wire-compatible with DTOs in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/`.
- **Circular imports:** Not detected among packages under `src/main/java/com/example/file_sync_client/`; dependencies flow from orchestration toward manifest, worker, repositories, and HTTP adapters.

## Anti-Patterns

### Client-Only Delete Contract

**What happens:** `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` declares `DELETE /files`, while `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java` has no delete mapping.
**Why it's wrong:** Local delete events handled by `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` target an endpoint absent from the referenced server and cannot complete against that implementation.
**Do this instead:** Align `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` only to implemented mappings in the server controller, or add the corresponding server endpoint in the server project through a separately authorized change.

### Transport and File Processing Combined

**What happens:** `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` owns queue consumption, path mapping, file splitting, checksum computation, retry policy, parallel execution, and Feign orchestration.
**Why it's wrong:** Each policy is harder to evolve and test independently, especially when adding downloads or conflict reconciliation.
**Do this instead:** Keep HTTP declarations in `src/main/java/com/example/file_sync_client/file_service/client/`, move multipart orchestration to a focused service under `src/main/java/com/example/file_sync_client/file_service/`, and retain queue dispatch in a thin worker at `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.

## Error Handling

**Strategy:** Contain failures at asynchronous boundaries, retry bounded remote operations, and log terminal failures without terminating the long-running watcher/worker loops.

**Patterns:**
- `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java` catches I/O and runtime failures around event dispatch and logs the affected path.
- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` retries each upload part three times, aborts the multipart session on failure, and wraps failures in `IOException`.
- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` retries remote delete three times before surfacing an `IOException`.
- `src/main/java/com/example/file_sync_client/exception/GlobalExceptionHandler.java` logs otherwise uncaught exceptions from application-managed threads.
- Remote application errors are represented by `AppException` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/common/exception/AppException.java` and pass through Feign as runtime failures to `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.

## Cross-Cutting Concerns

**Logging:** Use Log4j2 loggers as in `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`, `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`, and `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, configured by `src/main/resources/log4j2-spring.xml`.

**Validation:** Validate configured roots and reject symlinks in `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`; validate that outbound paths belong to a configured root in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`; rely on server-side request/session checks in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`.

**Authentication:** Supply the configured authorization header from `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`; the remote controller obtains the authenticated user through `CustomUserDetails` in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.

---

*Architecture analysis: 2026-08-15*
