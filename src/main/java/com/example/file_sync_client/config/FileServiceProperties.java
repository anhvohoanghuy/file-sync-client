package com.example.file_sync_client.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "file-service")
public record FileServiceProperties(
        String authorization,
        String username,
        String password,
        String deviceId
) {
    @ConstructorBinding
    public FileServiceProperties {
        authorization = authorization == null ? "" : authorization;
        username = username == null ? "" : username;
        password = password == null ? "" : password;
        deviceId = deviceId == null || deviceId.isBlank()
                ? "local-device" : deviceId;
    }

    /** Compatibility constructor removed with static authorization in Task 2. */
    public FileServiceProperties(String authorization, String deviceId) {
        this(authorization, "", "", deviceId);
    }

    @Override
    public String toString() {
        return "FileServiceProperties[authorization=<redacted>, username="
                + username + ", password=<redacted>, deviceId=" + deviceId + "]";
    }
}
