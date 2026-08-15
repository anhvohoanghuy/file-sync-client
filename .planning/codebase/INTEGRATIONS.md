# External Integrations

**Analysis Date:** 2026-08-15

## APIs & External Services

**Upstream File Sync REST API:**
- `file-sync-service` - Receives multipart uploads from the local watcher; the client uses Spring Cloud OpenFeign in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` and the service implements its upload controller in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.
  - Base origin: `${FILE_SERVICE_URL}` with default `http://localhost:8080` from `src/main/resources/application.properties`.
  - Base paths: The service has no servlet context path; API groups are `/auth`, `/users`, and `/files/uploads` in the three presentation controllers under `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/`.
  - SDK/Client: `spring-cloud-starter-openfeign`, declared in `pom.xml`.
  - Auth: `Authorization: Bearer <access JWT>` for every `/files/**` and `/users/**` request; `AuthenticationService` logs in from external username/password configuration, retains tokens in memory, and supplies the current header to protected calls.
  - Device identity: `X-Device-Id` is mandatory on upload initiation; the client sources it from `FILE_SERVICE_DEVICE_ID` in `src/main/resources/application.properties`.

### Implemented service endpoint contract

| Method and path | Auth and headers | Request | Successful response | Client coverage |
|---|---|---|---|---|
| `POST /auth/register` | Public; metadata may be inferred from `User-Agent`, remote IP, and `X-Forwarded-For` | `RegisterLocalRequest { username: String, email: String, password: String }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/application/dto/RegisterLocalRequest.java` | `201 AuthResponse { accessToken: String, refreshToken: String, tokenType: String, accessExpiresIn: long, refreshExpiresIn: long }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/application/dto/AuthResponse.java` | Not represented or called by the client under `src/main/java/` |
| `POST /auth/login` | Public; metadata may be inferred from the same HTTP headers | `LoginRequest { username: String, password: String }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/application/dto/LoginRequest.java` | `200 AuthResponse` | Implemented by `AuthenticationService.startSession()` through the absolute Feign route; credentials and token DTOs have redacted string representations |
| `POST /auth/refresh` | Public | `RefreshTokenRequest { refreshToken: String }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/application/dto/RefreshTokenRequest.java` | `200 AuthResponse` | Implemented as synchronized proactive refresh with complete token-pair rotation |
| `POST /auth/logout` | Public according to `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/infrastructure/security/SecurityConfig.java` | `RefreshTokenRequest { refreshToken: String }` | `204` with no body | Implemented as best-effort revocation that always clears local token state |
| `GET /users/me` | Bearer access JWT | No body | `200 UserProfileResponse { id: UUID, name: String, email: String, emailVerified: boolean, emailVerifiedAt: Instant|null, roles: Set<String> }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/identity_context/application/dto/UserProfileResponse.java` | Called by `AuthenticationService.startSession()` before the session becomes available to workers |
| `GET /users/{id}` | Bearer access JWT | UUID path variable | `200 Optional<User>`; `User` exposes `id`, `name`, `email`, `emailVerified`, `emailVerifiedAt`, `userRoles`, and derived `roles` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/identity_context/domain/model/aggregate/User.java` | Not represented or called; this endpoint exposes a domain aggregate rather than a stable response DTO |
| `POST /files/uploads` | Bearer access JWT and required `X-Device-Id` | `UploadRequest { path: String, fileName: String, size: Long, contentType: String, checksum: String }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/UploadRequest.java` | `200 UploadInitiationResponse { fileUploadId: UUID, objectKey: String, bucket: String, status: FileStatus, relativePath: String, warning: String|null }` | Implemented as `initiate(...)` with matching fields in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` and `src/main/java/com/example/file_sync_client/file_service/dto/UploadRequest.java` |
| `PUT /files/uploads/{fileUploadId}/parts/{partNumber}` | Bearer access JWT; `Content-Type: application/octet-stream`; positive `Content-Length` required | Raw bytes; UUID upload id and integer part number >= 1 | `200 UploadPartResponse { fileUploadId: UUID, partNumber: int, etag: String, status: FileStatus }` | Implemented as `uploadPart(...)`; `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` sends parts of at most 20 MiB with up to three attempts |
| `POST /files/uploads/{fileUploadId}/complete` | Bearer access JWT | `CompleteUploadRequest { partNumbers: List<Integer>, expectedChecksum: String|null }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/dto/CompleteUploadRequest.java` | `200 UploadCompletionResponse { fileUploadId: UUID, objectKey: String, size: long, checksum: String, status: FileStatus }` | Implemented as `complete(...)` with matching records under `src/main/java/com/example/file_sync_client/file_service/dto/` |
| `POST /files/uploads/{fileUploadId}/abort` | Bearer access JWT | No body | `204` with no body | Implemented as `abort(...)`; invoked after multipart failure by `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` |

- All service errors use `ApiErrorResponse { code: String, message: String, timestamp: Instant }` from `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/common/exception/ApiErrorResponse.java`; the client has no matching error DTO and treats Feign failures as generic runtime exceptions in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- `FileStatus` values match exactly between `src/main/java/com/example/file_sync_client/file_service/dto/FileStatus.java` and `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/domain/model/enums/FileStatus.java`: `PENDING`, `INITIATED`, `UPLOADING`, `VERIFYING`, `COMPLETED`, `AVAILABLE`, `CONFLICTED`, `FAILED`, `ABORTED`, `CHECKSUM_MISMATCH`, and `DELETED`.
- No REST controller beyond `AuthController`, `UserController`, and `FileController` is present under `E:/Java/file-sync-service/src/main/java/`; no WebSocket, STOMP, `@MessageMapping`, or `@ServerEndpoint` implementation is present in the service source.

## Data Storage

**Databases:**
- Local SQLite manifest - Tracks configured roots and file metadata for the client.
  - Connection: Fixed local JDBC URL in `src/main/resources/application.properties`; no database credential is required.
  - Client: Spring Data JPA repositories in `src/main/java/com/example/file_sync_client/repo/` with entities in `src/main/java/com/example/file_sync_client/entity/`.
  - Schema management: Hibernate `ddl-auto=update` in `src/main/resources/application.properties`; no migration tool is configured in `pom.xml`.
- Upstream MySQL - Persists users, tokens, roles, and synchronized-file metadata for `file-sync-service`.
  - Connection: Spring datasource configuration in `E:/Java/file-sync-service/src/main/resources/application.properties`.
  - Client: Spring Data JPA and MySQL Connector/J declared in `E:/Java/file-sync-service/pom.xml`.

**File Storage:**
- Local filesystem roots - Observed via Java NIO in `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`; roots are bound by `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`.
- Upstream MinIO - Stores uploaded parts and composed objects through `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/infrastructure/storage/MinioFileStorageService.java`.
  - SDK/Client: MinIO Java SDK 9.0.3 declared in `E:/Java/file-sync-service/pom.xml`.
  - Connection/auth: External Spring properties under `minio.*`, bound by `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/config/MinioProperties.java`; never place their values in client source.
  - Default development endpoint: port 9100; bucket selection is configured by `E:/Java/file-sync-service/src/main/resources/application.properties`.

**Caching:**
- Upstream Redis - Tracks upload-session expiration in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/infrastructure/cache/FileUploadRedisService.java`.
- Default development Redis location uses port 6379, configured by `E:/Java/file-sync-service/src/main/resources/application.properties`; the Java client does not connect to Redis directly.
- Refresh-token cache is process-local rather than Redis-backed in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/infrastructure/cache/InMemoryRefreshTokenCache.java`; the database remains its source of truth.

## Authentication & Identity

**Auth Provider:**
- Custom local username/password authentication plus JWT access and refresh tokens - Implemented by `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/presentation/AuthController.java` and `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/application/AuthService.java`.
  - Implementation: `JwtAuthenticationFilter` accepts only `Authorization` values beginning with `Bearer `, validates an `ACCESS` token, and loads the user in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/infrastructure/security/JwtAuthenticationFilter.java`.
  - Token storage: `AuthenticationService` keeps the active access/refresh pair and expiry metadata only in process memory; `FileServiceProperties` contains external credentials with redacted `toString()` output.
  - Session management: The client logs in, validates `/users/me`, refreshes once inside a fixed pre-expiry skew, atomically accepts refresh-token rotation, and performs best-effort logout. Reactive 401 recovery remains planned separately.

**OAuth Integrations:**
- Not implemented by the REST controllers; `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/auth/presentation/AuthController.java` constructs local-auth requests only.

## Monitoring & Observability

**Error Tracking:**
- None detected in `pom.xml` or `src/main/java/`.

**Analytics:**
- None detected in `pom.xml` or `src/main/java/`.

**Logs:**
- Log4j2 writes client logs according to `src/main/resources/log4j2-spring.xml`; file path and root level are selected by `LOG_FILE` and `LOG_LEVEL_ROOT` in `src/main/resources/application.properties`.
- Feign failures are logged by `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`; structured upstream `ApiErrorResponse` fields are not decoded.

## CI/CD & Deployment

**Hosting:**
- Client: No managed hosting integration detected; run the executable Spring Boot JAR on each machine that owns synchronized roots, as defined by `pom.xml` and `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`.
- Upstream: Local/container-oriented infrastructure is present in `E:/Java/file-sync-service/docker-compose.yml`; the service itself runs as a Spring Boot process on the default HTTP port 8080. Do not copy inline infrastructure credentials from that file.

**CI Pipeline:**
- None detected under `.github/` or other CI configuration in the client repository.

## Environment Configuration

**Development:**
- Required client env vars/properties: `FILE_SERVICE_URL`, `FILE_SERVICE_USERNAME`, `FILE_SERVICE_PASSWORD`, `FILE_SERVICE_DEVICE_ID`, and at least one `sync.roots[...]`; logging may be overridden with `LOG_FILE` and `LOG_LEVEL_ROOT` as declared or bound by `src/main/resources/application.properties` and `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`.
- Secrets location: Use process environment or external Spring configuration for `FILE_SERVICE_PASSWORD`; no `.env` file is present at the client project root, and credentials must not be committed.
- Mock/stub services: `AuthFlowContractTests` uses JDK `HttpServer` to exercise login, refresh, logout, and current-user routes through a real Feign proxy; the older application test still stubs the upload methods and unsupported delete declaration.

**Staging:**
- Environment-specific setup is not detected in the client repository; point `FILE_SERVICE_URL`, `FILE_SERVICE_USERNAME`, and `FILE_SERVICE_PASSWORD` at the staging service through external configuration in `src/main/resources/application.properties`.

**Production:**
- Secrets management is not prescribed by the repository; supply the bearer credential outside version control and plan automatic token acquisition/refresh before production use of `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.
- Upstream service configuration groups include datasource, Redis, MinIO, JWT, and CORS properties in `E:/Java/file-sync-service/src/main/resources/application.properties` and the corresponding property classes under `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/`.

## Webhooks & Callbacks

**Incoming:**
- None. The client is a background process with no REST controller or web-server dependency in `pom.xml`; the upstream service has no webhook-specific controller under `E:/Java/file-sync-service/src/main/java/`.

**Outgoing:**
- Filesystem events are the local callback source through Java NIO `WatchService` in `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`; they result in REST calls, not webhooks.
- WebSockets are not available: neither repository implements a WebSocket/STOMP endpoint. Remote-to-local changes cannot be pushed to the client through the current upstream contract.

## Exact Client Integration Gaps

1. **Remote delete is wired to a nonexistent endpoint.** `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java` declares `DELETE /files?relativePath=...` and `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` retries it, but `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java` implements only `/files/uploads/**` and has no `@DeleteMapping`. The actual service will return 404/405 instead of the 204 response assumed by `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.
2. **Authentication-failure replay is not yet implemented.** The client now establishes, proactively refreshes, validates, and revokes sessions, but a protected request that independently receives a 401 is not yet decoded and replayed; structured error handling remains a later phase plan.
3. **Remote-to-local sync has no service contract.** The service exposes no file list, metadata lookup, download, delta cursor, long polling, or WebSocket endpoint under `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/`. The client-side placeholder `rescanDirectory(...)` in `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` is empty, so the current system is local-to-remote upload only.
4. **Empty files cannot complete.** `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` splits an empty file into zero parts and calls complete with an empty `partNumbers` list, while `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java` rejects an empty list with `PARTS_REQUIRED`. The initiated upload remains incomplete until timeout/abort handling resolves it.
5. **Server-assigned conflict paths are ignored.** The service may change `relativePath` and set `warning` in `UploadInitiationResponse` when duplicate content/location is detected, as implemented by `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/application/service/FileService.java`. `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` keeps only `fileUploadId`, so the local manifest in `src/main/java/com/example/file_sync_client/entity/SyncEntry.java` never records the server-assigned path or warning.
6. **Local manifest success/failure state is not integrated with API results.** `src/main/java/com/example/file_sync_client/entity/SyncEntry.java` defines `markSynced(...)` and `markFailed(...)`, but `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java` has no repository dependency and never invokes them after upload, checksum, abort, or delete outcomes. Entries can remain `PENDING` or `PENDING_DELETE` even after remote operations.
7. **Structured service errors are discarded.** `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/common/exception/ApiErrorResponse.java` provides machine-readable error codes, but no equivalent DTO or Feign error decoder exists in `src/main/java/com/example/file_sync_client/`; retry behavior cannot distinguish authentication, validation, conflict, not-found, and transient infrastructure failures.
8. **Required runtime roots are absent from checked-in configuration.** `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java` defaults to an empty list and `src/main/resources/application.properties` declares no `sync.roots[...]`, so `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` starts successfully but watches and synchronizes zero roots unless external configuration is supplied.
9. **The test stub overstates backend compatibility.** `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java` fabricates success for `DELETE /files`, does not exercise real JWT security or `ApiErrorResponse`, and therefore cannot catch the missing delete controller in `E:/Java/file-sync-service/src/main/java/org/example/file_sync_service/file_context/presentation/FileController.java`.

---

*Integration audit: 2026-08-15*
*Update when adding/removing external services*
