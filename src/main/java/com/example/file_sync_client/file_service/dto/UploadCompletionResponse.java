package com.example.file_sync_client.file_service.dto;

import java.util.UUID;

public record UploadCompletionResponse(
        UUID fileUploadId,
        String objectKey,
        long size,
        String checksum,
        FileStatus status
) {
}
