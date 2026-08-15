# Coding Conventions

**Analysis Date:** 2026-08-15

## Naming Patterns

**Files:**
- Name Java source files after their single public top-level type in PascalCase, such as `FileSyncWorker.java`, `FileServiceClient.java`, and `UploadRequest.java` under `src/main/java/com/example/file_sync_client/`.
- Name unit and Spring integration test classes with the `Tests` suffix so Maven Surefire discovers them, as in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java` and `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.
- Keep new package names lowercase. Existing packages use underscores (`file_sync_client`, `file_service`) in `src/main/java/com/example/file_sync_client/`; do not add more mixed-case packages like the existing `src/main/java/com/example/file_sync_client/Dto/` package.

**Functions:**
- Use lower camelCase and verb-led names for operations: `uploadFile`, `deleteRemoteFile`, `registerRecursively`, and `reconcileConfiguredRoots` in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`, and `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`.
- Use intention-revealing test method names without a `test` prefix, such as `initiatesUploadsPartsAndCompletesFile` in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Use `get`/`set` names only for mutable JavaBean configuration and persistence types, as in `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java` and `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`; use record accessors for immutable DTOs in `src/main/java/com/example/file_sync_client/file_service/dto/`.

**Variables:**
- Use lower camelCase for locals, fields, and parameters, including `fileUploadId`, `relativePath`, and `uploadedPartNumbers` in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Use plural nouns for collections (`parts`, `uploads`, `messages`) and semantic singular nouns for elements (`upload`, `message`) in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` and `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`.
- Declare immutable dependencies and executor references `final`; constructor injection is the default in `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`, while Lombok-generated constructor injection is used in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Name constants in upper snake case, as demonstrated by `MAX_PART_SIZE_BYTES`, `UPLOAD_THREAD_COUNT`, and retry limits in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.

**Types:**
- Use PascalCase for classes, interfaces, records, and enums throughout `src/main/java/com/example/file_sync_client/`.
- Use records for immutable transport/configuration values (`UploadRequest`, `CompleteUploadRequest`, `FileServiceProperties`) in `src/main/java/com/example/file_sync_client/file_service/dto/` and `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`.
- Use enums with upper snake case values for closed state sets, as in `src/main/java/com/example/file_sync_client/file_service/dto/FileStatus.java` and `src/main/java/com/example/file_sync_client/entity/SyncStatus.java`.
- Keep Feign clients as interfaces named for the remote service, following `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.

## Code Style

**Formatting:**
- No formatter plugin or repository-level editor configuration is defined in `pom.xml` or the project root; preserve the established four-space indentation visible in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Put opening braces on the declaration line and use one statement per line, following `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`.
- Wrap long method calls and signatures one argument per line, keeping continuation indentation consistent with `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Prefer explicit braces even for one-line branches and loops, as used in `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.

**Linting:**
- No Checkstyle, Spotless, PMD, or Error Prone configuration is detected in `pom.xml`; reviewers and tests currently enforce style manually.
- Treat compiler warnings and IDE inspections as guidance, but do not assume an automated style gate exists in `pom.xml`.
- Keep code Java 17-compatible because `pom.xml` sets `<java.version>17</java.version>`; do not introduce APIs from later JDKs.

## Import Organization

**Order:**
1. Place static test imports first, followed by a blank line, as in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
2. Group project imports (`com.example.file_sync_client...`) together, then third-party framework imports (`jakarta...`, `lombok...`, `org...`) in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
3. Group JDK imports (`java...`) together and separate them with a blank line; existing source order varies between `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` and `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, so new or touched files should use project, third-party, then JDK consistently.
4. Avoid wildcard imports. Replace the existing wildcard in `src/main/java/com/example/file_sync_client/manifest/ManifestService.java` with explicit repository imports when that file is touched.

**Path Aliases:**
- No Java import aliases or custom module aliases are used; imports resolve from the Maven source roots configured by convention in `pom.xml`.
- Use the full base package `com.example.file_sync_client` for new client code, matching `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java`.

## Error Handling

**Patterns:**
- Declare recoverable filesystem failures as `IOException` at public boundaries, then wrap lower-level runtime/async failures with an operation-specific message in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Restore the interrupt flag before returning or wrapping an `InterruptedException`, following `uploadFile` and `run` in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Catch expected exceptions narrowly; use `RuntimeException` only at background-thread boundaries where the process must continue, as in `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.
- Validate boundary inputs early with `Objects.requireNonNull`, `IllegalArgumentException`, or checked failures, following `splitFile` and `relativePath` in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- On a multipart failure after initiation, attempt a best-effort abort and preserve the original failure as the cause, following `abortQuietly` in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- For endpoint integration changes, assert Feign error behavior explicitly rather than swallowing remote 4xx/5xx responses; the existing success contract is exercised in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.

## Logging

**Framework:** Apache Log4j 2 through `spring-boot-starter-log4j2` in `pom.xml` and configuration in `src/main/resources/log4j2-spring.xml`.

**Patterns:**
- Declare `private static final Logger LOGGER = LogManager.getLogger(CurrentClass.class)`, following `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Use parameterized `{}` placeholders instead of string concatenation, following retry and lifecycle messages in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` and `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`.
- Log lifecycle transitions at `info`, recoverable/retried failures at `warn`, terminal background-operation failures at `error`, and expected shutdown details at `debug`, following `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.
- Pass the exception as the final logging argument when a stack trace is useful, following `src/main/java/com/example/file_sync_client/exception/GlobalExceptionHandler.java`.
- Never log the authorization value stored by `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`; log upload IDs, part numbers, relative paths, and attempt counts instead.

## Comments

**When to Comment:**
- Comment lifecycle, concurrency, protocol, or non-obvious intent; the uncaught-thread behavior is documented in `src/main/java/com/example/file_sync_client/exception/GlobalExceptionHandler.java`.
- Do not narrate straightforward code. Most methods in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` are self-documenting through names and types.
- Replace placeholder comments with implemented behavior or a tracked plan before relying on the method; `rescanDirectory` in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` is currently only a documented placeholder.

**Javadoc:**
- Javadoc is sparse and not mandatory for ordinary private methods in `src/main/java/com/example/file_sync_client/`.
- Add Javadoc to public protocol abstractions and non-obvious lifecycle hooks when extending `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` or background services under `src/main/java/com/example/file_sync_client/file_service/`.
- For DTO contract fields, prefer concise record component names and add Javadoc only when wire semantics are ambiguous in `src/main/java/com/example/file_sync_client/file_service/dto/`.

## Function Design

**Size:** Keep methods focused on one protocol or filesystem step. Extract initiation, part upload, completion, checksum, and abort helpers as demonstrated in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.

**Parameters:**
- Use typed domain/JDK values (`Path`, `UUID`, records) instead of maps or untyped payloads in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` and `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- Pass endpoint headers and path/query variables explicitly in Feign method signatures, following `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- Use constructor injection for Spring dependencies; do not add field injection to production code under `src/main/java/com/example/file_sync_client/`.

**Return Values:**
- Return response records for JSON endpoint bodies and `ResponseEntity<Void>` for no-content operations in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- Return empty immutable collections instead of `null`, following `List.of()` in `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`.
- Return `Optional` from repository lookups rather than `null`, following `src/main/java/com/example/file_sync_client/repo/SyncEntryRepository.java`.

## Module Design

**Exports:**
- Organize code by responsibility under `config`, `entity`, `repo`, `manifest`, and `file_service` in `src/main/java/com/example/file_sync_client/`.
- Keep the remote HTTP declaration isolated in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, wire DTOs in `src/main/java/com/example/file_sync_client/file_service/dto/`, and orchestration in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Keep Spring configuration properties typed and centralized in `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java` and `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`.

**Barrel Files:** Not applicable to Java; classes are imported directly from their package paths under `src/main/java/com/example/file_sync_client/`.

---

*Convention analysis: 2026-08-15*
