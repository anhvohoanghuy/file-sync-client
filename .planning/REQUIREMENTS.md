# Requirements: File Sync Client

**Defined:** 2026-08-15
**Core Value:** Local file changes reach the remote file service reliably without requiring a manually copied access token.

## v1 Requirements

### Authentication

- [x] **AUTH-01**: Client logs in through `POST /auth/login` using externally configured credentials without logging secrets.
- [x] **AUTH-02**: Client stores tokens in memory and refreshes access through `POST /auth/refresh` before expiry or after an authentication failure.
- [x] **AUTH-03**: Client performs best-effort `POST /auth/logout` with the active refresh token during graceful shutdown.
- [x] **AUTH-04**: Client validates the authenticated account through `GET /users/me` before starting file watchers.

### Upload Lifecycle

- [x] **UPLD-01**: Client uploads non-empty files using the service's initiate, part, and complete endpoint contracts with required bearer and device headers; zero-byte files are recorded locally as unsupported/failed before initiate and produce no service call.
- [x] **UPLD-02**: Client calls `POST /files/uploads/{id}/abort` after a terminal failure that occurs after upload initiation.
- [x] **UPLD-03**: Client records the server-returned upload status, checksum, object key, relative path, and warning where the local manifest model permits it.

### Error Handling

- [x] **ERR-01**: Client decodes `ApiErrorResponse` and distinguishes authentication, validation/conflict, not-found, and transient service failures.
- [x] **ERR-02**: Retry behavior is bounded and only retries safe authentication refresh/replay or recoverable idempotent part-upload failures. Initiate and complete lost responses are terminal `UNKNOWN` outcomes because the service has no idempotency or reconciliation endpoint.

### Deletion Compatibility

- [x] **SYNC-01**: Local deletion no longer calls the nonexistent `DELETE /files` endpoint and remains explicitly represented as pending/unsupported.

### Verification

- [x] **TEST-01**: HTTP contract tests cover login, refresh, logout, current-user validation, initiate, part, complete, abort, structured errors, and absence of remote-delete calls.
- [x] **TEST-02**: Existing watcher/manifest behavior remains compatible and the full Maven test suite passes on Java 17.

## v2 Requirements

### Persistent Encrypted Session

- [ ] **SESS-01**: SQLite stores only a versioned encrypted refresh-session envelope and non-sensitive operational metadata; access tokens, passwords, and plaintext refresh tokens are never persisted.
- [ ] **SESS-02**: Persistent sessions default to Windows DPAPI CurrentUser protection with UI disabled and configuration-bound optional entropy; when protection is unsupported or unavailable, enabled persistence fails closed and an explicit property is required for memory-only operation.
- [ ] **SESS-03**: A versioned direct-JDBC migration adds the singleton protected-session table to an existing Phase 1 SQLite database without changing manifest data, and replace/clear operations are transactional, atomic, and rollback-safe.
- [ ] **SESS-04**: Startup loads and decrypts a valid refresh session, calls `POST /auth/refresh`, validates `GET /users/me`, durably replaces the rotated protected refresh session, and only then publishes the new access token in memory before synchronization starts.
- [ ] **SESS-05**: Missing sessions use normal login; local expiry, corruption, wrong binding, unsupported envelope version, and definite service revocation/reuse/expiry clear local state and require relogin, while transient or ambiguous remote failures fail startup without destroying a potentially recoverable encrypted session.
- [ ] **SESS-06**: Login and every runtime refresh persist the authoritative rotated refresh session before publishing the corresponding access token; persistence failure publishes no partial session and performs bounded credential cleanup.
- [ ] **SESS-07**: Logout clears the encrypted local row and in-memory token pair even when remote logout fails, and refresh/logout races are linearized so stale generations cannot restore cleared credentials.
- [ ] **SESS-08**: Java 17 tests cover DPAPI/fail-closed selection, schema migration, atomic rollback, plaintext absence, startup restore, token rotation, invalid-session recovery, logout, and concurrent refresh/logout while the sibling service repository remains unchanged.

### Remote Synchronization

- **RSYN-01**: Client downloads and applies remote file changes when the service exposes list/download/delta endpoints.
- **RSYN-02**: Client propagates local deletions when the service exposes a delete endpoint.
- **RSYN-03**: Client receives real-time remote changes when the service exposes a streaming or WebSocket contract.

## Out of Scope

| Feature | Reason |
|---------|--------|
| `POST /auth/register` | Account provisioning is outside unattended runtime behavior. |
| `GET /users/{id}` | The client only needs `GET /users/me`. |
| Service-side API additions | The service repository is read-only and lacks remote sync/delete contracts. |
| Persisting raw tokens/passwords | Violates the security boundary for a local sync agent. |
| Persisting access tokens, even encrypted | Access tokens are short-lived bearer credentials and are not required for restart recovery. |
| Plaintext, machine-wide, or home-grown crypto fallback | Phase 2 requires Windows-user-bound DPAPI or explicit memory-only operation. |
| Silent relogin after transport/5xx failure during refresh | A lost refresh response may already have rotated the server token; preserve the protected row and fail closed until the outcome is definite. |

## Traceability

| Requirement | Phase | Status |
|-------------|-------|--------|
| AUTH-01 | Phase 1 | Complete |
| AUTH-02 | Phase 1 | Complete |
| AUTH-03 | Phase 1 | Complete |
| AUTH-04 | Phase 1 | Complete |
| UPLD-01 | Phase 1 | Complete |
| UPLD-02 | Phase 1 | Complete |
| UPLD-03 | Phase 1 | Complete |
| ERR-01 | Phase 1 | Complete |
| ERR-02 | Phase 1 | Complete |
| SYNC-01 | Phase 1 | Complete |
| TEST-01 | Phase 1 | Complete |
| TEST-02 | Phase 1 | Complete |
| SESS-01 | Phase 2 | Planned |
| SESS-02 | Phase 2 | Planned |
| SESS-03 | Phase 2 | Planned |
| SESS-04 | Phase 2 | Planned |
| SESS-05 | Phase 2 | Planned |
| SESS-06 | Phase 2 | Planned |
| SESS-07 | Phase 2 | Planned |
| SESS-08 | Phase 2 | Planned |

**Coverage:**

- v1 requirements: 12 total
- v2 persistent-session requirements: 8 total
- Mapped to phases: 20
- Unmapped: 0

---
*Requirements defined: 2026-08-15*
*Last updated: 2026-08-15 after planning Phase 2 persistent encrypted sessions; implementation not started*
