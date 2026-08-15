package com.example.file_sync_client.file_service;

import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.AuthContracts.AuthResponse;
import com.example.file_sync_client.file_service.dto.AuthContracts.LoginRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.RefreshTokenRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.UserProfileResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Owns the process-local authenticated session for the sync client. */
@Service
public class AuthenticationService {

    static final Duration REFRESH_SKEW = Duration.ofSeconds(30);

    private static final Logger LOGGER =
            LogManager.getLogger(AuthenticationService.class);

    private final FileServiceClient fileServiceClient;
    private final FileServiceProperties properties;
    private final Clock clock;
    private final Object sessionMonitor = new Object();

    private Session session;
    private long generationCounter;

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
            session = candidate.withGeneration(++generationCounter);
        }
        return currentUser;
    }

    public String authorizationHeader() {
        return authorizationContext().authorizationHeader();
    }

    public AuthorizationContext authorizationContext() {
        Session snapshot;
        synchronized (sessionMonitor) {
            snapshot = requireSession();
        }
        if (!requiresRefresh(snapshot)) {
            return snapshot.authorizationContext();
        }
        return refreshIfRequired(snapshot);
    }

    public String refresh() {
        synchronized (sessionMonitor) {
            return refreshLocked(requireSession()).authorizationHeader();
        }
    }

    public AuthorizationContext refreshAfterAuthenticationFailure(
            long expectedGeneration
    ) {
        synchronized (sessionMonitor) {
            Session active = requireSession();
            if (active.generation() != expectedGeneration) {
                return active.authorizationContext();
            }
            return refreshLocked(active).authorizationContext();
        }
    }

    public void logout() {
        synchronized (sessionMonitor) {
            if (session == null) {
                return;
            }
            try {
                fileServiceClient.logout(
                        new RefreshTokenRequest(session.refreshToken()));
            } catch (RuntimeException failure) {
                LOGGER.warn("Remote logout failed; local session will be cleared");
            } finally {
                session = null;
            }
        }
    }

    private AuthorizationContext refreshIfRequired(Session snapshot) {
        synchronized (sessionMonitor) {
            Session active = requireSession();
            if (active != snapshot && !requiresRefresh(active)) {
                return active.authorizationContext();
            }
            if (!requiresRefresh(active)) {
                return active.authorizationContext();
            }
            return refreshLocked(active).authorizationContext();
        }
    }

    private Session refreshLocked(Session active) {
        AuthResponse response;
        try {
            response = fileServiceClient.refresh(
                    new RefreshTokenRequest(active.refreshToken()));
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Authentication token refresh failed");
        }
        Session replacement = sessionFrom(response)
                .withGeneration(++generationCounter);
        session = replacement;
        return replacement;
    }

    private boolean requiresRefresh(Session candidate) {
        Instant refreshAt = clock.instant().plus(REFRESH_SKEW);
        return !refreshAt.isBefore(candidate.accessExpiresAt());
    }

    private Session requireSession() {
        if (session == null) {
            throw new IllegalStateException("No authenticated session is active");
        }
        return session;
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
                clock.instant().plusSeconds(response.refreshExpiresIn()),
                0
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
        private final long generation;

        private Session(
                String tokenType,
                String accessToken,
                String refreshToken,
                Instant accessExpiresAt,
                Instant refreshExpiresAt,
                long generation
        ) {
            this.tokenType = tokenType;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.accessExpiresAt = accessExpiresAt;
            this.refreshExpiresAt = refreshExpiresAt;
            this.generation = generation;
        }

        private String authorizationHeader() {
            return tokenType + " " + accessToken;
        }

        private String refreshToken() {
            return refreshToken;
        }

        private Instant accessExpiresAt() {
            return accessExpiresAt;
        }

        private long generation() {
            return generation;
        }

        private AuthorizationContext authorizationContext() {
            return new AuthorizationContext(authorizationHeader(), generation);
        }

        private Session withGeneration(long replacementGeneration) {
            return new Session(tokenType, accessToken, refreshToken,
                    accessExpiresAt, refreshExpiresAt, replacementGeneration);
        }
    }

    public record AuthorizationContext(
            String authorizationHeader,
            long generation
    ) {
    }
}
