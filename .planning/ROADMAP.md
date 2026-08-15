# Roadmap: File Sync Client

## Overview

Two vertical phases establish a service-compatible sync client and then make its authenticated session restart-safe without persisting bearer access tokens. Phase 1 remains in verification; Phase 2 is planned only and has not been implemented.

## Phases

- [ ] **Phase 1: Service-Compatible Sync Client** - Integrate the complete appropriate auth, identity, and upload endpoint lifecycle with contract tests.
- [ ] **Phase 2: Persistent Encrypted Session** - Restore authentication across restarts using only a DPAPI-protected refresh session in SQLite.

## Phase Details

### Phase 1: Service-Compatible Sync Client

**Goal**: The background client authenticates itself and performs robust uploads strictly against the endpoints implemented by `file-sync-service`.
**Depends on**: Nothing (first phase)
**Requirements**: [AUTH-01, AUTH-02, AUTH-03, AUTH-04, UPLD-01, UPLD-02, UPLD-03, ERR-01, ERR-02, SYNC-01, TEST-01, TEST-02]
**Success Criteria** (what must be TRUE):

  1. Client starts with configured username/password, logs in, verifies `/users/me`, and refreshes expired access without manual token replacement.
  2. File upload uses initiate/part/complete and aborts unfinished server uploads after terminal failure.
  3. Structured service failures drive bounded retry decisions and secrets never appear in logs.
  4. Local delete events never call an endpoint absent from the service contract.
  5. Contract-focused tests and the existing Maven test suite pass on Java 17.

**Plans**: 8/8 plans executed; phase verification remains open

Plans:

- [x] 01-01-PLAN.md — Authenticate, refresh, validate identity, and logout through an in-memory session.
- [x] 01-02-PLAN.md — Gate startup on identity and coordinate authenticated shutdown cleanup before logout.
- [x] 01-03-PLAN.md — Decode structured failures and enforce operation-safe bounded recovery.
- [x] 01-04-PLAN.md — Run the authenticated multipart lifecycle with terminal abort and ambiguous-outcome guarantees.
- [x] 01-05-PLAN.md — Persist upload outcomes, remove unsupported deletion traffic, and verify the full suite.
- [x] 01-06-PLAN.md — Close verification and review gaps across upload state, stable snapshots, secure origins, and safe diagnostics.
- [x] 01-07-PLAN.md — Close parent-component provenance, immutable-byte, and active multipart cleanup races.
- [x] 01-08-PLAN.md — Settle accepted and unsubmitted multipart work after executor rejection.

### Phase 2: Persistent Encrypted Session

**Goal**: The Windows client resumes a service session after restart without storing an access token or any plaintext credential on disk.
**Depends on**: Phase 1 authentication lifecycle and service error taxonomy (execution complete, verification still open)
**Requirements**: [SESS-01, SESS-02, SESS-03, SESS-04, SESS-05, SESS-06, SESS-07, SESS-08]
**Success Criteria** (what must be TRUE):

  1. The existing SQLite database contains only DPAPI-protected refresh-session ciphertext and non-sensitive schema metadata; access tokens stay memory-only.
  2. On Windows, startup restores and rotates a valid refresh token before watchers start; an unsupported protector fails closed unless memory-only mode was explicitly selected.
  3. Expired, revoked, reused, corrupt, wrongly bound, or unsupported local sessions are removed and followed by a fresh login; transient refresh failures neither expose a partial session nor destroy recoverable ciphertext.
  4. Schema creation, token rotation, replacement, and deletion are atomic under failure and concurrent refresh/logout cannot resurrect a stale session.
  5. Focused security/contract tests and the full Maven suite pass on Java 17 while `E:/Java/file-sync-service` remains unchanged.

**Plans**: 0/3 plans executed

Plans:

- [ ] 02-01-PLAN.md — Add the versioned protected envelope and fail-closed Windows DPAPI protection boundary.
- [ ] 02-02-PLAN.md — Add the explicit SQLite migration and atomic singleton ciphertext store.
- [ ] 02-03-PLAN.md — Integrate startup restore, rotation, relogin, logout, concurrency, and end-to-end security contracts.

> Planning boundary: these Phase 2 artifacts describe future implementation only. Creating this roadmap and the three plans does not authorize source, test, configuration, dependency, or service-repository changes.

## Progress

| Phase | Plans Complete | Status | Completed |
|-------|----------------|--------|-----------|
| 1. Service-Compatible Sync Client | 8/8 | Verifying |  |
| 2. Persistent Encrypted Session | 0/3 | Planned - no implementation started |  |
