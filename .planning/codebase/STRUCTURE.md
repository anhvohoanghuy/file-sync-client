# Codebase Structure

**Analysis Date:** 2026-08-15

## Directory Layout

```text
file_sync_client/
├── .codex/                    # Project-local GSD runtime, agents, and skills
├── .mvn/                      # Maven Wrapper metadata
├── .planning/codebase/        # GSD codebase maps
├── data/                      # Runtime SQLite database files (ignored)
├── logs/                      # Runtime log output (ignored)
├── src/
│   ├── main/
│   │   ├── java/com/example/file_sync_client/
│   │   │   ├── config/        # Spring beans and outbound-service properties
│   │   │   ├── Dto/           # Filesystem change messages
│   │   │   ├── entity/        # Local JPA manifest model
│   │   │   ├── exception/     # JVM-wide uncaught exception logging
│   │   │   ├── file_service/  # Watcher, worker, HTTP client, and wire DTOs
│   │   │   ├── manifest/      # Root configuration and reconciliation logic
│   │   │   └── repo/          # Spring Data repositories
│   │   └── resources/         # Spring and Log4j2 configuration
│   └── test/java/com/example/file_sync_client/
│       └── file_service/      # Worker unit tests
├── .gitignore                 # Generated/runtime file exclusions
├── mvnw / mvnw.cmd            # Maven Wrapper entry points
└── pom.xml                    # Java, Spring Boot, Spring Cloud, and dependency build
```

The referenced server is a sibling project at `E:/Java/file-sync-service/`. Its file API is rooted at `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/`; it is an external integration reference and must not receive changes from work scoped to this client.

## Directory Purposes

**`src/main/java/com/example/file_sync_client/`:**
- Purpose: Application root and component-scan boundary.
- Contains: Spring Boot entry point, startup runner, and feature packages.
- Key files: `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java`, `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`.

**`src/main/java/com/example/file_sync_client/config/`:**
- Purpose: Define Spring infrastructure beans and typed external-service settings.
- Contains: Queue/`WatchService` factories and `file-service` configuration properties.
- Key files: `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java`, `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`.

**`src/main/java/com/example/file_sync_client/Dto/`:**
- Purpose: Represent internal filesystem-change events.
- Contains: Immutable event records and event-type enums.
- Key files: `src/main/java/com/example/file_sync_client/Dto/FileChangeMessage.java`, `src/main/java/com/example/file_sync_client/Dto/FileChangeType.java`.

**`src/main/java/com/example/file_sync_client/entity/`:**
- Purpose: Model the client-side durable manifest.
- Contains: JPA root/entry entities and sync/type enums.
- Key files: `src/main/java/com/example/file_sync_client/entity/SyncRoot.java`, `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`, `src/main/java/com/example/file_sync_client/entity/SyncStatus.java`, `src/main/java/com/example/file_sync_client/entity/SyncEntryType.java`.

**`src/main/java/com/example/file_sync_client/repo/`:**
- Purpose: Provide persistence queries over local manifest entities.
- Contains: Spring Data `JpaRepository` interfaces.
- Key files: `src/main/java/com/example/file_sync_client/repo/SyncRootRepository.java`, `src/main/java/com/example/file_sync_client/repo/SyncEntryRepository.java`.

**`src/main/java/com/example/file_sync_client/manifest/`:**
- Purpose: Configure sync roots and reconcile filesystem state with the SQLite manifest.
- Contains: `@ConfigurationProperties`, transactional recursive scanning, event-to-manifest updates, and initial work generation.
- Key files: `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`, `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`.

**`src/main/java/com/example/file_sync_client/file_service/`:**
- Purpose: Observe file changes and execute synchronization operations.
- Contains: Long-running watcher/worker components plus the `client/` and `dto/` transport subpackages.
- Key files: `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`, `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.

**`src/main/java/com/example/file_sync_client/file_service/client/`:**
- Purpose: Hold declarative outbound HTTP API adapters.
- Contains: OpenFeign interfaces only; keep filesystem processing out of this directory.
- Key files: `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.

**`src/main/java/com/example/file_sync_client/file_service/dto/`:**
- Purpose: Mirror request and response JSON for the referenced server endpoints.
- Contains: Records for initiation, part upload, completion, and the shared remote status enum.
- Key files: `src/main/java/com/example/file_sync_client/file_service/dto/UploadRequest.java`, `src/main/java/com/example/file_sync_client/file_service/dto/UploadInitiationResponse.java`, `src/main/java/com/example/file_sync_client/file_service/dto/UploadPartResponse.java`, `src/main/java/com/example/file_sync_client/file_service/dto/CompleteUploadRequest.java`, `src/main/java/com/example/file_sync_client/file_service/dto/UploadCompletionResponse.java`, `src/main/java/com/example/file_sync_client/file_service/dto/FileStatus.java`.

**`src/main/java/com/example/file_sync_client/exception/`:**
- Purpose: Register cross-thread exception reporting.
- Contains: The default JVM uncaught exception handler component.
- Key files: `src/main/java/com/example/file_sync_client/exception/GlobalExceptionHandler.java`.

**`src/main/resources/`:**
- Purpose: Configure the Spring application, external service, datasource, and logging.
- Contains: Property configuration and Log4j2 XML.
- Key files: `src/main/resources/application.properties`, `src/main/resources/log4j2-spring.xml`.

**`src/test/java/com/example/file_sync_client/`:**
- Purpose: Verify Spring/Feign wiring and HTTP contract encoding.
- Contains: A Spring context test and an embedded HTTP-server contract test.
- Key files: `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.

**`src/test/java/com/example/file_sync_client/file_service/`:**
- Purpose: Verify multipart worker behavior independently of a live server.
- Contains: Mockito-based unit tests using temporary files.
- Key files: `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.

## Key File Locations

**Entry Points:**
- `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java`: JVM/Spring Boot entry point and Feign activation.
- `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`: Post-context startup entry point for reconciliation, watcher registration, and background tasks.
- `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`: Operating-system filesystem-event entry point.
- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`: Queue-consumer entry point for outbound synchronization.

**Configuration:**
- `pom.xml`: Java 17, Spring Boot 4.1.0, Spring Cloud 2025.1.2, OpenFeign, JPA, SQLite, Log4j2, Lombok, and test dependencies.
- `src/main/resources/application.properties`: Application name, logging, file-service base URL/auth/device keys, Feign timeouts, and SQLite/JPA settings.
- `src/main/resources/log4j2-spring.xml`: Log4j2 destinations and formatting.
- `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java`: Runtime queue and watch-service beans.
- `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`: Typed `file-service.authorization` and `file-service.device-id` binding.
- `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`: Typed `sync.roots` binding.

**Core Logic:**
- `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`: Filesystem-to-database reconciliation and change classification.
- `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`: Recursive watch registration and event debouncing.
- `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`: Multipart upload/delete orchestration.
- `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`: Remote HTTP endpoint declarations.
- `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`: Local file metadata and sync-state transitions.

**Testing:**
- `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`: Feign path/header/body serialization against an embedded HTTP server.
- `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`: Chunking, checksum, upload, retry, abort, and delete behavior.

**Referenced Service Contract:**
- `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`: Implemented HTTP routes for initiation, part upload, completion, and abort.
- `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`: Multipart semantics, validation, state transitions, and storage coordination.
- `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/`: Authoritative server payload shapes mirrored by the client.
- `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/domain/service/IFileStorageService.java`: Server-side storage port used after HTTP requests arrive.

## Naming Conventions

**Files:**
- Java types use PascalCase filenames, as in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` and `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`.
- Spring Data repositories end in `Repository`, as in `src/main/java/com/example/file_sync_client/repo/SyncEntryRepository.java`.
- Configuration-property holders end in `Properties`, as in `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java` and `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`.
- Declarative outbound adapters end in `Client`, as in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- HTTP payload types use purpose plus `Request`/`Response`, as in `src/main/java/com/example/file_sync_client/file_service/dto/UploadRequest.java` and `src/main/java/com/example/file_sync_client/file_service/dto/UploadCompletionResponse.java`.
- Tests end in `Tests`, as in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.

**Directories:**
- Java packages are lowercase snake_case where the application name requires it, as in `src/main/java/com/example/file_sync_client/` and `src/main/java/com/example/file_sync_client/file_service/`.
- Keep transport adapter interfaces in `src/main/java/com/example/file_sync_client/file_service/client/` and their wire-only types in `src/main/java/com/example/file_sync_client/file_service/dto/`.
- The existing internal event package is capitalized as `src/main/java/com/example/file_sync_client/Dto/`; use its exact case when importing current types, while new feature-local transport DTOs belong in the lowercase `file_service/dto/` package.

## Where to Add New Code

**New Remote File API Operation:**
- Primary code: Extend `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` when the operation shares the `/files` service and authentication contract.
- Wire models: Add records/enums to `src/main/java/com/example/file_sync_client/file_service/dto/`, matching fields in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/` exactly.
- Orchestration: Add the workflow to a focused service in `src/main/java/com/example/file_sync_client/file_service/`; call it from `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Tests: Add HTTP contract coverage to `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` and behavior coverage under `src/test/java/com/example/file_sync_client/file_service/`.

**New HTTP API Client:**
- Implementation: Place a new declarative OpenFeign interface beside the existing gateway at `src/main/java/com/example/file_sync_client/file_service/client/<Purpose>Client.java` when it belongs to the file-sync service.
- Registration: Add the new interface to `@EnableFeignClients` in `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java`, or switch that annotation to scan the package `com.example.file_sync_client.file_service.client`.
- Configuration: Bind non-secret URL/header/device settings through a typed record in `src/main/java/com/example/file_sync_client/config/`; expose only property names in `src/main/resources/application.properties` and inject secret values at runtime.
- Tests: Create `src/test/java/com/example/file_sync_client/file_service/client/<Purpose>ClientTests.java` or extend `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` for shared file-service routes.

**New Local Manifest Feature:**
- Primary code: Add reconciliation rules to `src/main/java/com/example/file_sync_client/manifest/ManifestService.java` or a new focused service under `src/main/java/com/example/file_sync_client/manifest/`.
- Persistence: Add entities/enums under `src/main/java/com/example/file_sync_client/entity/` and repositories under `src/main/java/com/example/file_sync_client/repo/`.
- Tests: Mirror the package under `src/test/java/com/example/file_sync_client/manifest/`.

**New Component/Module:**
- Implementation: Put filesystem/network synchronization components under `src/main/java/com/example/file_sync_client/file_service/`; put general Spring bean factories under `src/main/java/com/example/file_sync_client/config/`.
- Wiring: Prefer constructor injection consistent with `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` and `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.

**Utilities:**
- Shared helpers: Create `src/main/java/com/example/file_sync_client/util/` only for logic used across multiple feature packages; keep upload-only hashing/path helpers near `src/main/java/com/example/file_sync_client/file_service/`.

## Integration Placement and Contract Rules

**Endpoint source of truth:**
- Treat `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java` as the route/method/header source of truth.
- Treat `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/` as the JSON field/type source of truth.
- Keep the sibling server read-only for client-scoped work; implement client changes only under `E:/Java/file_sync_client/`.

**Current mapping:**
- `POST /files/uploads` maps to `initiate` in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` and `initiate` in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
- `PUT /files/uploads/{fileUploadId}/parts/{partNumber}` maps to `uploadPart` in both `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` and `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
- `POST /files/uploads/{fileUploadId}/complete` maps to `complete` in both `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` and `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
- `POST /files/uploads/{fileUploadId}/abort` maps to `abort` in both `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` and `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
- `DELETE /files` exists only in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`; no corresponding mapping exists in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.

## Special Directories

**`.codex/`:**
- Purpose: Project-local GSD Core workflows, agents, skills, and support files.
- Generated: Yes, by the GSD installation/update workflow.
- Committed: Determined by repository policy in `.gitignore`; preserve it unless the GSD workflow explicitly updates it.

**`.planning/`:**
- Purpose: GSD project state, roadmap, phase plans, and codebase maps such as `.planning/codebase/ARCHITECTURE.md`.
- Generated: Yes, by GSD workflows.
- Committed: Yes when the orchestrating GSD workflow records planning artifacts.

**`data/`:**
- Purpose: Runtime SQLite database files configured by `src/main/resources/application.properties`.
- Generated: Yes, at application runtime.
- Committed: No; database files are excluded by `.gitignore`.

**`logs/`:**
- Purpose: Runtime logs configured through `src/main/resources/application.properties` and `src/main/resources/log4j2-spring.xml`.
- Generated: Yes, at application runtime.
- Committed: No; the directory is excluded by `.gitignore`.

**`target/`:**
- Purpose: Maven compilation, test, and packaging output from `pom.xml`.
- Generated: Yes.
- Committed: No; the directory is excluded by `.gitignore`.

**`.idea/`:**
- Purpose: IntelliJ IDEA workspace metadata.
- Generated: Yes, by the IDE.
- Committed: No; the directory is excluded by `.gitignore`.

---

*Structure analysis: 2026-08-15*
