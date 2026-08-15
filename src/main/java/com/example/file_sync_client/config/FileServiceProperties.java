package com.example.file_sync_client.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "file-service")
public record FileServiceProperties(
        String username,
        String password,
        String deviceId
) {
    @ConstructorBinding
    public FileServiceProperties {
        username = username == null ? "" : username;
        password = password == null ? "" : password;
        deviceId = deviceId == null || deviceId.isBlank()
                ? "local-device" : deviceId;
    }

    @Override
    public String toString() {
        return "FileServiceProperties[username=" + username
                + ", password=<redacted>, deviceId=" + deviceId + "]";
    }
}
