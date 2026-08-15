---
schema_version: 1
open_count: 1
waived_count: 0
fixed_count: 0
total_count: 1
last_updated: 2026-08-15T05:11:20.407Z
---

# Broken Windows Ledger

> Cross-phase defect register. With `workflow.windows_enforce` enabled, `/gsd-ship` blocks while `open_count > 0`.
> Waive with `gsd-tools windows waive <id> "<reason>"` (reason required).
> Mark fixed with `gsd-tools windows fixed <id>`.

| id | phase | kind | file | line | description | status | reason | recorded_at | resolved_at |
|----|-------|------|------|------|-------------|--------|--------|-------------|-------------|
| 1 | 01 | stub | src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java | 304 | Pre-existing rescanDirectory no-op remains because the service exposes no remote reconciliation endpoint. | open |  | 2026-08-15T05:11:20.407Z |  |

````json
[
  {
    "id": 1,
    "kind": "stub",
    "phase": "01",
    "file": "src/main/java/com/example/file_sync_client/file_service/FileSyncWorker.java",
    "line": 304,
    "description": "Pre-existing rescanDirectory no-op remains because the service exposes no remote reconciliation endpoint.",
    "status": "open",
    "reason": "",
    "recorded_at": "2026-08-15T05:11:20.407Z",
    "resolved_at": null
  }
]
````
