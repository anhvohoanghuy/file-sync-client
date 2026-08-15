# Roadmap: File Sync Client API Integration

## Overview

One vertical phase replaces static-token and partially invented API behavior with a tested service-compatible flow: authenticate, validate identity, upload with abort/error recovery, and preserve unsupported deletion locally without issuing invalid HTTP requests.

## Phases

- [ ] **Phase 1: Service-Compatible Sync Client** - Integrate the complete appropriate auth, identity, and upload endpoint lifecycle with contract tests.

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

**Plans**: 8/8 plans executed

Plans:

- [x] 01-08-PLAN.md — Settle accepted and unsubmitted multipart work after executor rejection.
- [x] 01-07-PLAN.md — Close parent-component provenance, immutable-byte, and active multipart cleanup races.

- [x] 01-06-PLAN.md — Close verification and review gaps across upload state, stable snapshots, secure origins, and safe diagnostics.

- [x] 01-01-PLAN.md — Authenticate, refresh, validate identity, and logout through an in-memory session.
- [x] 01-02-PLAN.md — Gate startup on identity and coordinate authenticated shutdown cleanup before logout.
- [x] 01-03-PLAN.md — Decode structured failures and enforce operation-safe bounded recovery.
- [x] 01-04-PLAN.md — Run the authenticated multipart lifecycle with terminal abort and ambiguous-outcome guarantees.
- [x] 01-05-PLAN.md — Persist upload outcomes, remove unsupported deletion traffic, and verify the full suite.

## Progress

| Phase | Plans Complete | Status | Completed |
|-------|----------------|--------|-----------|
| 1. Service-Compatible Sync Client | 8/8 | Verifying |  |
