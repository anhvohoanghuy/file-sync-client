# Testing Patterns

**Analysis Date:** 2026-08-15

## Test Framework

**Runner:**
- JUnit Jupiter supplied by `spring-boot-starter-test` in `pom.xml`; Maven Surefire is inherited from the Spring Boot parent in `pom.xml`.
- Config: Maven project configuration in `pom.xml`; no separate JUnit platform or Surefire configuration file is detected.
- Java 17 and a valid `JAVA_HOME` are required by `pom.xml` and `mvnw.cmd`; the current shell cannot execute the suite because Java is not installed/on `PATH` and `JAVA_HOME` is unset.

**Assertion Library:**
- AssertJ fluent assertions from `spring-boot-starter-test` in `pom.xml`, used by both `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` and `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Mockito from `spring-boot-starter-test` in `pom.xml`, used for collaborator stubbing and interaction verification in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.

**Run Commands:**
```powershell
.\mvnw.cmd test                                      # Run all tests on Windows
.\mvnw.cmd -Dtest=FileSyncWorkerTests test          # Run one unit-test class
.\mvnw.cmd -Dtest=FileSyncClientApplicationTests test # Run the endpoint contract integration test
```

- No watch-mode command is configured in `pom.xml`; rerun the targeted Maven command after a change.
- No coverage plugin or report command is configured in `pom.xml`; add JaCoCo before treating coverage percentage as a quality gate.

## Test File Organization

**Location:**
- Mirror production packages under the separate Maven test root `src/test/java/`, as shown by `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java` for `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Place broad Spring context and Feign wire-contract coverage at `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.

**Naming:**
- Use `*Tests.java` for both unit and Spring integration tests so the inherited Surefire defaults in `pom.xml` discover them.
- Use behavior-oriented lower-camel-case test methods such as `retriesPartThreeTimesBeforeAbortingUpload` in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- If true external-infrastructure tests are added with an `*IT.java` suffix, configure Maven Failsafe in `pom.xml`; no Failsafe plugin exists currently.

**Structure:**
```text
src/test/java/com/example/file_sync_client/
├── FileSyncClientApplicationTests.java
└── file_service/
    └── FileSyncWorkerTests.java
```

## Test Structure

**Suite Organization:**
```java
class FileSyncWorkerTests {
    @TempDir
    private Path tempDirectory;

    @Test
    void initiatesUploadsPartsAndCompletesFile() throws IOException {
        Path file = tempDirectory.resolve("hello.txt");
        Files.writeString(file, "hello");
        FileServiceClient client = mock(FileServiceClient.class);
        // Stub remote responses, invoke one public behavior, then assert and verify.
    }
}
```

- This arrange-act-assert pattern is established in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.

**Patterns:**
- Create isolated filesystem state per test with `@TempDir`, as in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Construct the class under test directly for unit tests and mock only its network collaborator, following `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Use `try/finally` to stop `FileSyncWorker`'s executor after upload tests, following `initiatesUploadsPartsAndCompletesFile` in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Use `@SpringBootTest` plus `@DynamicPropertySource` for a real Feign proxy and runtime-selected HTTP port in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.
- Assert both returned values and outbound protocol details (HTTP method, path, headers, query, body) in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.

## Mocking

**Framework:** Mockito from `spring-boot-starter-test` in `pom.xml`; the JDK `HttpServer` is used as a lightweight HTTP stub in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.

**Patterns:**
```java
FileServiceClient client = mock(FileServiceClient.class);
when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
        .thenReturn(initiationResponse);

worker.uploadFile(file);

ArgumentCaptor<UploadRequest> request =
        ArgumentCaptor.forClass(UploadRequest.class);
verify(client).initiate(eq("Bearer test"), eq("test-device"), request.capture());
assertThat(request.getValue().fileName()).isEqualTo("hello.txt");
```

- Match the current collaborator-stubbing and capture pattern in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.

**What to Mock:**
- Mock `FileServiceClient` when testing retry, abort, path calculation, checksum, and orchestration behavior in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Stub only the remote HTTP server when testing Feign serialization and routing from `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, following `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.
- Mock repository interfaces from `src/main/java/com/example/file_sync_client/repo/` for focused `ManifestService` unit tests unless persistence mapping itself is under test.

**What NOT to Mock:**
- Do not mock `Path`, `Files`, byte arrays, checksums, or temporary files when testing `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`; use `@TempDir` as in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Do not mock DTO records under `src/main/java/com/example/file_sync_client/file_service/dto/`; instantiate contract-realistic values directly.
- Do not mock the Feign proxy in endpoint contract tests for `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`; otherwise HTTP annotations, headers, serialization, and query encoding remain unverified.

## Fixtures and Factories

**Test Data:**
```java
private SyncRootsProperties syncRootsProperties() {
    SyncRootsProperties properties = new SyncRootsProperties();
    properties.setRoots(List.of(tempDirectory));
    return properties;
}
```

- Keep small, test-local factories such as `syncRootsProperties` in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Use fixed UUIDs and deterministic JSON in endpoint tests, following `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`, so path and response assertions remain stable.

**Location:**
- Fixtures currently live inside their owning test classes in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` and `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Add shared fixtures under `src/test/java/com/example/file_sync_client/support/` only when at least two test classes need identical setup; no shared support package exists currently.

## Coverage

**Requirements:** No numeric coverage threshold is enforced because `pom.xml` has no JaCoCo or other coverage plugin.

**Current Coverage:**
- Eight historical tests are reported passing in `target/surefire-reports/`: two in `FileSyncClientApplicationTests` and six in `FileSyncWorkerTests`; these reports are build artifacts rather than a current run.
- The current shell cannot refresh results because `mvnw.cmd` reports an invalid/unset `JAVA_HOME`; install/configure Java 17 before accepting test status from `pom.xml`.
- Direct coverage exists for file splitting, empty files, multipart orchestration, upload retry/abort, remote deletion, delete retry, Spring context creation, and Feign success-wire behavior in `src/test/java/com/example/file_sync_client/`.
- No direct tests cover `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`, `src/main/java/com/example/file_sync_client/manifest/ManifestService.java`, `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`, repositories/entities under `src/main/java/com/example/file_sync_client/repo/` and `src/main/java/com/example/file_sync_client/entity/`, configuration defaults in `src/main/java/com/example/file_sync_client/config/`, or the uncaught exception lifecycle in `src/main/java/com/example/file_sync_client/exception/GlobalExceptionHandler.java`.

**View Coverage:**
```powershell
# Not available until JaCoCo is added to pom.xml.
.\mvnw.cmd test
```

## Test Types

**Unit Tests:**
- Test public worker behavior with real temporary files, a direct `FileSyncWorker` instance, and a mocked `FileServiceClient` in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Assert retry counts and absence of invalid follow-up calls with Mockito `times` and `never` in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Add focused unit suites beside the corresponding packages for `src/main/java/com/example/file_sync_client/manifest/ManifestService.java` and `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java` before modifying reconciliation or watcher behavior.

**Integration Tests:**
- `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` starts a Spring context, replaces `file-service.url` dynamically, and sends actual Feign HTTP requests to an in-process JDK server.
- Treat this suite as a client wire-contract test: verify exact methods and paths, required `Authorization` and `X-Device-Id` headers, `Content-Type`, positive `Content-Length`, query encoding, request JSON, no-content status, and response deserialization for `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- Align tests with the provider contract in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`: the provider exposes initiate, upload-part, complete, and abort under `/files/uploads`; it does not expose the client's current `DELETE /files` declaration.
- Keep upload request/response fixtures structurally aligned with provider DTOs in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/` and client DTOs in `src/main/java/com/example/file_sync_client/file_service/dto/`.
- Add one test per provider endpoint plus one complete lifecycle test in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`; isolate captured requests per test with setup/cleanup so request counts do not depend on method execution order.
- Add negative contract tests in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` for missing authentication, missing `X-Device-Id`, non-positive/missing part `Content-Length`, invalid JSON, and representative 4xx/5xx Feign exceptions based on `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
- Do not call the live `file-sync-service` from the default `mvn test`; keep the provider repository read-only and use the in-process server for deterministic client tests.

**E2E Tests:**
- Not used in `src/test/java/com/example/file_sync_client/`; there is no test that starts both `file_sync_client` and `E:/Java/file-sync-service/` with their persistence, Redis, and object-storage dependencies.
- If added, place E2E tests behind an explicit Maven profile in `pom.xml` and use Maven Failsafe naming/configuration so `mvn test` remains fast and deterministic.

## Common Patterns

**Async Testing:**
```java
try {
    worker.uploadFile(file);
} finally {
    worker.stopUploadExecutor();
}

verify(client, times(FileSyncWorker.MAX_UPLOAD_ATTEMPTS))
        .uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any());
```

- Ensure executor-owning code is stopped in `finally`, as in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- Avoid sleeps for watcher/debounce tests of `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`; inject or expose a controllable scheduler/clock before adding deterministic timing assertions.
- For parallel multipart behavior in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`, use thread-safe captured collections and bounded synchronization rather than timing assumptions.

**Error Testing:**
```java
assertThatThrownBy(() -> worker.uploadFile(file))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("Cannot upload file");

verify(client).abort("Bearer test", uploadId);
verify(client, never()).complete(any(), any(), any());
```

- Assert exception type and stable message fragments, then verify cleanup and prohibited calls, following `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- For Feign errors from `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`, assert the HTTP status and safe error metadata; do not assert or log authorization values from `src/main/java/com/example/file_sync_client/config/FileServiceProperties.java`.

---

*Testing analysis: 2026-08-15*
