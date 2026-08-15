package com.example.file_sync_client.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import java.net.URI;

@ConfigurationProperties(prefix = "file-service")
public record FileServiceProperties(
        URI url,
        String username,
        String password,
        String deviceId
) {
    @ConstructorBinding
    public FileServiceProperties {
        url = url == null ? URI.create("https://localhost:8080") : url;
        username = username == null ? "" : username;
        password = password == null ? "" : password;
        deviceId = deviceId == null || deviceId.isBlank()
                ? "local-device" : deviceId;
    }

    public FileServiceProperties(
            String username,
            String password,
            String deviceId
    ) {
        this(URI.create("https://localhost:8080"),
                username, password, deviceId);
    }

    public FileServiceProperties(
            String url,
            String username,
            String password,
            String deviceId
    ) {
        this(URI.create(url), username, password, deviceId);
    }

    @Override
    public String toString() {
        return "FileServiceProperties[url=" + url + ", username=" + username
                + ", password=<redacted>, deviceId=" + deviceId + "]";
    }
}
