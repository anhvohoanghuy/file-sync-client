package com.example.file_sync_client.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "file-service")
public record FileServiceProperties(
        String authorization,
        String deviceId
) {
    public FileServiceProperties {
        authorization = authorization == null ? "" : authorization;
        deviceId = deviceId == null || deviceId.isBlank()
                ? "local-device" : deviceId;
    }
}
