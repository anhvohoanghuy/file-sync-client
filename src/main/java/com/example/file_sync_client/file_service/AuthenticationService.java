package com.example.file_sync_client.file_service;

import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.AuthContracts.AuthResponse;
import com.example.file_sync_client.file_service.dto.AuthContracts.LoginRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.UserProfileResponse;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Owns the process-local authenticated session for the sync client. */
@Service
public class AuthenticationService {

    private final FileServiceClient fileServiceClient;
    private final FileServiceProperties properties;
    private final Clock clock;
    private final Object sessionMonitor = new Object();

    private Session session;

    @Autowired
    public AuthenticationService(
            FileServiceClient fileServiceClient,
            FileServiceProperties properties
    ) {
        this(fileServiceClient, properties, Clock.systemUTC());
    }

    AuthenticationService(
            FileServiceClient fileServiceClient,
            FileServiceProperties properties,
            Clock clock
    ) {
        this.fileServiceClient = fileServiceClient;
        this.properties = properties;
        this.clock = clock;
    }

    public UserProfileResponse startSession() {
        String username = requireCredential(properties.username(), "username");
        String password = requireCredential(properties.password(), "password");

        AuthResponse response;
        try {
            response = fileServiceClient.login(new LoginRequest(username, password));
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Authentication login failed");
        }

        Session candidate = sessionFrom(response);
        UserProfileResponse currentUser;
        try {
            currentUser = fileServiceClient.currentUser(candidate.authorizationHeader());
        } catch (RuntimeException failure) {
            throw new IllegalStateException(
                    "Authenticated identity validation failed");
        }
        if (currentUser == null || currentUser.id() == null) {
            throw new IllegalStateException(
                    "Authenticated identity validation returned no user");
        }

        synchronized (sessionMonitor) {
            session = candidate;
        }
        return currentUser;
    }

    public String authorizationHeader() {
        synchronized (sessionMonitor) {
            if (session == null) {
                throw new IllegalStateException("No authenticated session is active");
            }
            return session.authorizationHeader();
        }
    }

    public void logout() {
        synchronized (sessionMonitor) {
            session = null;
        }
    }

    private Session sessionFrom(AuthResponse response) {
        if (response == null) {
            throw new IllegalStateException("Authentication returned no response");
        }
        String accessToken = requireResponseValue(
                response.accessToken(), "access token");
        String refreshToken = requireResponseValue(
                response.refreshToken(), "refresh token");
        String tokenType = requireResponseValue(
                response.tokenType(), "token type");
        if (response.accessExpiresIn() <= 0 || response.refreshExpiresIn() <= 0) {
            throw new IllegalStateException(
                    "Authentication returned invalid token expiry metadata");
        }
        return new Session(
                tokenType,
                accessToken,
                refreshToken,
                clock.instant().plusSeconds(response.accessExpiresIn()),
                clock.instant().plusSeconds(response.refreshExpiresIn())
        );
    }

    private String requireCredential(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "file-service." + name + " must be configured");
        }
        return value;
    }

    private String requireResponseValue(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "Authentication returned no " + name);
        }
        return value;
    }

    private static final class Session {
        private final String tokenType;
        private final String accessToken;
        private final String refreshToken;
        private final Instant accessExpiresAt;
        private final Instant refreshExpiresAt;

        private Session(
                String tokenType,
                String accessToken,
                String refreshToken,
                Instant accessExpiresAt,
                Instant refreshExpiresAt
        ) {
            this.tokenType = tokenType;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.accessExpiresAt = accessExpiresAt;
            this.refreshExpiresAt = refreshExpiresAt;
        }

        private String authorizationHeader() {
            return tokenType + " " + accessToken;
        }
    }
}
