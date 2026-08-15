# Technology Stack

**Analysis Date:** 2026-08-15

## Languages

**Primary:**
- Java 17 - All client application and test code under `src/main/java/` and `src/test/java/`; the compiler level is declared in `pom.xml`.

**Secondary:**
- XML - Maven and Log4j2 configuration in `pom.xml` and `src/main/resources/log4j2-spring.xml`.
- Java properties - Runtime configuration in `src/main/resources/application.properties`.
- YAML - Local infrastructure definition exists in `docker-compose.yml`; do not copy credential values from this file into source or planning artifacts.

## Runtime

**Environment:**
- JVM 17 or newer compatible with Java 17 bytecode - Required by `pom.xml`.
- Spring Boot command-line/background process - `src/main/java/com/example/file_sync_client/FileSyncClientApplication.java` starts the context and `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java` starts filesystem watcher and sync worker threads.
- No browser, servlet container, or client-side JavaScript runtime is used by the sync client; `pom.xml` does not include `spring-boot-starter-web`.

**Package Manager:**
- Apache Maven 3.9.16 via Maven Wrapper 3.3.4 - Version pinned in `.mvn/wrapper/maven-wrapper.properties`.
- Lockfile: Not applicable to Maven; resolved versions are controlled by `pom.xml`, the Spring Boot parent BOM, and the Spring Cloud BOM.

## Frameworks

**Core:**
- Spring Boot 4.1.0 - Dependency injection, lifecycle, configuration properties, JPA bootstrap, and executable packaging via `pom.xml`.
- Spring Cloud 2025.1.2 / OpenFeign - Declarative HTTP integration with the upstream file service in `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- Spring Data JPA / Hibernate - Local manifest persistence through `src/main/java/com/example/file_sync_client/repo/SyncRootRepository.java` and `src/main/java/com/example/file_sync_client/repo/SyncEntryRepository.java`.

**Testing:**
- JUnit Jupiter from `spring-boot-starter-test` - Unit and context/integration tests in `src/test/java/`.
- AssertJ and Mockito from `spring-boot-starter-test` - Assertions and Feign-client mocks in `src/test/java/com/example/file_sync_client/file_service/FileSyncWorkerTests.java`.
- JDK `HttpServer` - In-process HTTP contract stub in `src/test/java/com/example/file_sync_client/FileSyncClientApplicationTests.java`.

**Build/Dev:**
- Spring Boot Maven Plugin 4.1.0 - Executable application packaging in `pom.xml`.
- Maven Compiler Plugin managed by Spring Boot - Java compilation and Lombok annotation processing in `pom.xml`.
- Lombok - Constructor and accessor generation in files such as `src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java`.

## Key Dependencies

**Critical:**
- `spring-cloud-starter-openfeign` managed by Spring Cloud 2025.1.2 - Sends multipart-upload lifecycle requests to the upstream API from `src/main/java/com/example/file_sync_client/file_service/client/FileServiceClient.java`.
- `spring-boot-starter-data-jpa` 4.1.0-managed - Persists the local sync manifest modeled by `src/main/java/com/example/file_sync_client/entity/SyncRoot.java` and `src/main/java/com/example/file_sync_client/entity/SyncEntry.java`.
- `sqlite-jdbc` 3.46.1.0 - Stores client-only manifest state in the SQLite database configured by `src/main/resources/application.properties`.
- `hibernate-community-dialects` 7.x managed by Spring Boot - Supplies the SQLite dialect selected in `src/main/resources/application.properties`.
- `spring-boot-starter-json` and `spring-boot-http-converter` 4.1.0-managed - Serialize request/response DTOs for OpenFeign as configured in `pom.xml`.

**Infrastructure:**
- Java NIO `WatchService` - Watches configured roots in `src/main/java/com/example/file_sync_client/file_service/FileWatcherService.java`.
- Log4j2 via `spring-boot-starter-log4j2` - File and console logging configured by `src/main/resources/log4j2-spring.xml` and `src/main/resources/application.properties`.
- Upstream `file-sync-service` - Spring Boot 4.1.0 / Java 17 REST service defined by `E:/Java/file-sync-service/pom.xml`; it depends on MySQL, Redis, MinIO, and JWT authentication.

## Configuration

**Environment:**
- Configure the client through Spring properties and environment placeholders in `src/main/resources/application.properties`.
- `FILE_SERVICE_URL` selects the upstream origin; the default contract origin is `http://localhost:8080` and has no servlet context path.
- `FILE_SERVICE_USERNAME` and `FILE_SERVICE_PASSWORD` provide the sync-agent credentials; access and refresh tokens are acquired by `AuthenticationService` and retained only in process memory.
- `FILE_SERVICE_DEVICE_ID` identifies the local device; upload initiation and the client-side delete request use it.
- `LOG_FILE` and `LOG_LEVEL_ROOT` control logging in `src/main/resources/application.properties`.
- Configure one or more `sync.roots[...]` values for `src/main/java/com/example/file_sync_client/manifest/SyncRootsProperties.java`; no root is declared in the checked-in `src/main/resources/application.properties`.
- No `.env` file is present at the project root; keep authorization material in process environment or external Spring configuration, not committed source.

**Build:**
- `pom.xml` defines Java 17, Spring Boot 4.1.0, Spring Cloud 2025.1.2, dependencies, annotation processing, and packaging.
- `.mvn/wrapper/maven-wrapper.properties`, `mvnw`, and `mvnw.cmd` provide the reproducible Maven 3.9.16 entry point.
- `src/main/resources/log4j2-spring.xml` configures Log4j2 appenders and layout.

## Platform Requirements

**Development:**
- JDK 17+, filesystem permissions for every configured sync root, and network access to the upstream service URL are required by `src/main/java/com/example/file_sync_client/SyncApplicationRunner.java`.
- Use `mvnw.cmd` on Windows or `./mvnw` on Unix-like systems; the watcher uses the platform-default Java NIO provider in `src/main/java/com/example/file_sync_client/config/SyncConfiguration.java`.
- A reachable upstream service is required for real sync; its default HTTP port is 8080 because `E:/Java/file-sync-service/src/main/resources/application.properties` declares no `server.port` override.

**Production:**
- Deployment target is a long-running executable Spring Boot JAR on the machine whose local files are synchronized; packaging is defined in `pom.xml`.
- The process needs durable write access to `./data/` for SQLite and `./logs/` for logs, as configured in `src/main/resources/application.properties`.
- The upstream environment must provide `file-sync-service` plus its MySQL, Redis, and MinIO dependencies described by `E:/Java/file-sync-service/pom.xml` and `E:/Java/file-sync-service/src/main/resources/application.properties`.

---

*Stack analysis: 2026-08-15*
*Update after major dependency changes*
