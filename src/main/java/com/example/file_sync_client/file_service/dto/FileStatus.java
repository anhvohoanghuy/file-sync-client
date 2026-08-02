package com.example.file_sync_client.file_service.dto;

public enum FileStatus {
    PENDING,
    INITIATED,
    UPLOADING,
    VERIFYING,
    COMPLETED,
    AVAILABLE,
    CONFLICTED,
    FAILED,
    ABORTED,
    CHECKSUM_MISMATCH,
    DELETED
}
