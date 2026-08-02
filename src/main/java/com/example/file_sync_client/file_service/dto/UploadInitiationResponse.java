package com.example.file_sync_client.file_service.dto;

import java.util.UUID;

public record UploadInitiationResponse(
        UUID fileUploadId,
        String objectKey,
        String bucket,
        FileStatus status,
        String relativePath,
        String warning
) {
}
