package com.example.file_sync_client.file_service.dto;

public record UploadRequest(
        String path,
        String fileName,
        Long size,
        String contentType,
        String checksum
) {
}
