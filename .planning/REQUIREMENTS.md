# Requirements: File Sync Client API Integration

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

**Coverage:**

- v1 requirements: 12 total
- Mapped to phases: 12
- Unmapped: 0

---
*Requirements defined: 2026-08-15*
*Last updated: 2026-08-15 after Plan 01-08 submit-rejection gap closure*
