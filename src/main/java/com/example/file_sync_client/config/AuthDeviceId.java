package com.example.file_sync_client.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;

/** An installation label, not proof of identity. Never uses hardware identifiers. */
public final class AuthDeviceId {
    private static final String FALLBACK = UUID.randomUUID().toString();
    private AuthDeviceId() {}

    public static String resolve(String configured) {
        return resolve(configured, Path.of(System.getProperty("user.home"), ".file-sync-client", "auth-device-id"));
    }

    static String resolve(String configured, Path identityFile) {
        if (configured != null && configured.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")
                && !configured.equalsIgnoreCase("local-device") && !configured.equalsIgnoreCase("web-client") && !configured.equalsIgnoreCase("default") && !configured.equalsIgnoreCase("unknown")) {
            return configured;
        }
        try {
            Files.createDirectories(identityFile.getParent());
            if (!Files.exists(identityFile, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.writeString(identityFile, UUID.randomUUID().toString(), StandardCharsets.US_ASCII,
                            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                } catch (FileAlreadyExistsException raced) {
                    // Another process created the same installation ID.
                }
            }
            if (Files.isRegularFile(identityFile, LinkOption.NOFOLLOW_LINKS) && Files.size(identityFile) == 36) {
                String raw = Files.readString(identityFile, StandardCharsets.US_ASCII);
                return UUID.fromString(raw).toString();
            }
        } catch (IOException | IllegalArgumentException | SecurityException ignored) {
            // A read-only home is valid for headless containers; keep a process-stable, random label.
        }
        return FALLBACK;
    }
}
