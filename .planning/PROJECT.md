# File Sync Client API Integration

## What This Is

This Spring Boot background client watches configured local directories and synchronizes file changes to `file-sync-service`. The current milestone makes the client use every service endpoint that is appropriate for an unattended sync agent, with authentication, resilient upload lifecycle handling, and contract-level tests.

## Core Value

Local file changes reach the remote file service reliably without requiring a manually copied access token.

## Requirements

### Validated

- ✓ Local filesystem events are detected and persisted in a SQLite manifest.
- ✓ Files can be uploaded through initiate, multipart upload, and complete operations when a valid bearer token is supplied.

### Active

- [ ] Authenticate with the service using configured username/password and keep access credentials valid through refresh.
- [ ] Validate the authenticated identity with `GET /users/me` before starting synchronization.
- [ ] Use the complete upload lifecycle, including aborting failed uploads.
- [ ] Match structured service errors and retry only recoverable failures.
- [ ] Stop calling the nonexistent remote-delete endpoint while preserving an explicit local deletion state.
- [ ] Verify the client contract against HTTP stubs matching the service controllers and DTOs.

### Out of Scope

- Account registration through `POST /auth/register` — provisioning user accounts is an administrative/bootstrap concern, not a background sync responsibility.
- Arbitrary user lookup through `GET /users/{id}` — the client only needs the identity represented by its own token.
- Remote-to-local sync, remote delete, download, listing, delta cursors, and WebSockets — the service exposes no such contract.
- Changes to `E:/Java/file-sync-service` — it is a read-only contract source for this milestone.

- Zero-byte remote upload is contractually unsupported: the service requires a positive part `Content-Length` and cannot complete an upload with no parts. The client records these files locally as unsupported and makes no service call.

## Context

- The target client is `E:/Java/file_sync_client`; the upstream service is `E:/Java/file-sync-service`.
- GSD mapping documents under `.planning/codebase/` describe the current architecture, service DTOs, endpoint coverage, conventions, tests, and concerns.
- The service exposes authentication endpoints under `/auth`, current-user identity under `/users/me`, and multipart upload endpoints under `/files/uploads`.
- The client currently accepts a static `FILE_SERVICE_AUTHORIZATION` value, ignores abort, discards structured API errors, and declares `DELETE /files`, which the service does not implement.

- The multipart contract exposes neither idempotency keys nor upload-status reconciliation. Lost responses from initiate or complete are ambiguous terminal outcomes; the client records `UNKNOWN` and does not blindly replay them.

## Constraints

- **Tech stack**: Java 17, Spring Boot, Spring Cloud OpenFeign, JPA/SQLite — preserve the established stack.
- **Compatibility**: Keep external configuration property-driven and avoid committing credentials.
- **Security**: Passwords and refresh/access tokens must stay out of logs, entities, planning docs, and Git.
- **Repository boundary**: Modify only `E:/Java/file_sync_client`; do not alter the dirty service worktree.
- **Contract authority**: Service controllers and DTOs are the source of truth; do not invent unsupported endpoints.

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Integrate all endpoints appropriate to a headless sync agent | User approved full compatible endpoint scope | — Pending |
| Exclude register and arbitrary user lookup | They are not needed during normal sync-agent operation | — Pending |
| Treat remote delete as unsupported | No matching service controller exists | — Pending |
| Keep the service repository read-only | It contains unrelated uncommitted user changes | — Pending |

Additional contract-derived decisions:

- Treat zero-byte upload as locally unsupported because the provider requires at least one positive-length part.
- Do not replay ambiguous initiate/complete calls because the provider exposes neither idempotency keys nor reconciliation.

---
*Last updated: 2026-08-15 after GSD codebase mapping and scope approval*
