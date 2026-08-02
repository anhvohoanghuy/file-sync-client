package com.example.file_sync_client.file_service.dto;

import java.util.List;

public record CompleteUploadRequest(
        List<Integer> partNumbers,
        String expectedChecksum
) {
}
