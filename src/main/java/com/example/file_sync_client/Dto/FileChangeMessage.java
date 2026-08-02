package com.example.file_sync_client.Dto;

import java.nio.file.Path;

public record FileChangeMessage(
        FileChangeType type,
        Path path) {}
