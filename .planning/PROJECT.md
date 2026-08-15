# File Sync Client

## What This Is

This Spring Boot background client watches configured local directories and synchronizes file changes to `file-sync-service`. Phase 1 established the service-compatible authentication and upload lifecycle. Phase 2 will add restart-safe authentication by keeping only an encrypted refresh-token session in the existing SQLite database while keeping access tokens memory-only.

## Core Value

Local file changes reach the remote file service reliably without requiring a manually copied access token.

## Requirements

### Validated

- Local filesystem events are detected and persisted in a SQLite manifest.
- Files can be uploaded through initiate, multipart upload, and complete operations when a valid bearer token is supplied.
- The client implements the service-compatible login, refresh, current-user, logout, upload, abort, error, and unsupported-delete behavior described by Phase 1; Phase 1 remains under verification.

### Active

- [ ] Persist only DPAPI-protected refresh-session ciphertext in SQLite; never persist an access token or plaintext credential.
- [ ] Restore a valid protected session at startup, rotate it through `POST /auth/refresh`, validate `GET /users/me`, and commit the rotated refresh token before exposing its access token.
- [ ] Clear invalid local sessions and require a fresh login after expiry, definite revocation/reuse, corruption, or logout.
- [ ] Fail closed when secure platform protection is unavailable, with an explicit property to select memory-only operation instead of any plaintext fallback.
- [ ] Verify migration, transactional replacement, rollback, concurrency, DPAPI, and secret-absence guarantees on Java 17.

### Out of Scope

- Account registration through `POST /auth/register` — provisioning user accounts is an administrative/bootstrap concern, not a background sync responsibility.
- Arbitrary user lookup through `GET /users/{id}` — the client only needs the identity represented by its own token.
- Remote-to-local sync, remote delete, download, listing, delta cursors, and WebSockets — the service exposes no such contract.
- Changes to `E:/Java/file-sync-service` — it is a read-only contract source.
- Cross-platform encrypted persistence in Phase 2 — Windows DPAPI CurrentUser is the only approved persistent protector; non-Windows systems may use explicit memory-only mode but never a weaker on-disk fallback.
- Zero-byte remote upload — the service requires a positive part `Content-Length` and cannot complete an upload with no parts. The client records these files locally as unsupported and makes no service call.

## Context

- The target client is `E:/Java/file_sync_client`; the upstream service is `E:/Java/file-sync-service`.
- The service exposes authentication endpoints under `/auth`, current-user identity under `/users/me`, and multipart upload endpoints under `/files/uploads`.
- The service rotates refresh tokens transactionally: a successful refresh marks the submitted token used and returns a new authoritative pair.
- The service reports `accessExpiresIn` and `refreshExpiresIn` in milliseconds, matching its JWT properties and `Instant.plusMillis` persistence logic.
- The client currently keeps a complete token pair only in process memory and uses Hibernate `ddl-auto=update` for the existing `sync_roots` and `sync_entries` tables.
- The multipart contract exposes neither idempotency keys nor upload-status reconciliation. Lost responses from initiate or complete are ambiguous terminal outcomes; the client records `UNKNOWN` and does not blindly replay them.

## Constraints

- **Tech stack**: Java 17, Spring Boot, Spring Cloud OpenFeign, JPA/SQLite — preserve the established stack; use direct JDBC only for the explicit protected-session schema/transaction boundary.
- **Compatibility**: Keep external configuration property-driven and avoid committing credentials.
- **Security**: Passwords and refresh/access tokens must stay out of logs, JPA entities, planning docs, and Git. SQLite may contain only protected refresh-session ciphertext plus non-sensitive schema metadata; access tokens remain process-memory-only.
- **Repository boundary**: Modify only `E:/Java/file_sync_client`; do not alter the dirty service worktree.
- **Contract authority**: Service controllers, DTOs, `TokenSerivce`, and JWT configuration are the source of truth; do not invent unsupported endpoints or token units.

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Integrate all endpoints appropriate to a headless sync agent | User approved full compatible endpoint scope | Implemented in Phase 1; verification open |
| Exclude register and arbitrary user lookup | They are not needed during normal sync-agent operation | Retained |
| Treat remote delete as unsupported | No matching service controller exists | Implemented in Phase 1 |
| Keep the service repository read-only | It contains unrelated uncommitted user changes | Required |
| Use Windows DPAPI CurrentUser for persistent sessions | It binds decryption to the Windows user without introducing an application-managed encryption key | Planned for Phase 2 |
| Fail closed outside supported protection | Silent plaintext or machine-wide fallback would violate the session boundary | Planned for Phase 2 |
| Store a versioned encrypted envelope in a direct-JDBC singleton table | Secret lifecycle needs explicit migration and transaction semantics rather than Hibernate `ddl-auto` | Planned for Phase 2 |
| Persist a rotated refresh session before publishing its access token | The service invalidates the old refresh token during every successful refresh | Planned for Phase 2 |
| Preserve ciphertext after transient/ambiguous refresh failure | A lost refresh response may already have rotated the token; destructive fallback would erase the only recovery evidence | Planned for Phase 2 |

---
*Last updated: 2026-08-15 after planning Phase 2 persistent encrypted sessions; no Phase 2 implementation has started*
