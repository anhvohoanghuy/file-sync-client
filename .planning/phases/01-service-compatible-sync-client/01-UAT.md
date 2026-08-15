---
status: testing
phase: 01-service-compatible-sync-client
source: [01-VERIFICATION.md]
started: 2026-08-15T06:50:00Z
updated: 2026-08-15T06:50:00Z
---

## Current Test

number: 1
name: Real HTTPS service integration smoke test
expected: |
  Login and /users/me succeed; exactly one initiate/part/complete lifecycle occurs;
  local checksum, remote status, object key, relative path, warning, and sync timestamp
  match the service response; graceful shutdown completes cleanup before logout.
awaiting: user response

## Tests

### 1. Real HTTPS service integration smoke test

expected: Configure a real HTTPS file-sync-service account and storage backend, start the client, create a non-empty file inside a configured root, confirm one completed multipart upload and matching local manifest metadata, then stop the client gracefully and confirm cleanup precedes logout.
result: [pending]

## Summary

total: 1
passed: 0
issues: 0
pending: 1
skipped: 0
blocked: 0

## Gaps
