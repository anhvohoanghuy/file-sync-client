package com.example.file_sync_client.file_service.dto;

import java.util.UUID;

public record UploadPartResponse(
        UUID fileUploadId,
        int partNumber,
        String etag,
        FileStatus status
) {
}
