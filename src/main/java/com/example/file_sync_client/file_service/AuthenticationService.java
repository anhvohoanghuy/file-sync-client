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
import java.net.URI;
import java.util.Locale;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** Owns the process-local authenticated session for the sync client. */
@Service
public class AuthenticationService {

    static final Duration REFRESH_SKEW = Duration.ofSeconds(30);

    private static final Logger LOGGER =
            LogManager.getLogger(AuthenticationService.class);

    private final FileServiceClient fileServiceClient;
    private final FileServiceProperties properties;
    private final Clock clock;
    private final boolean devProfileActive;
    private final Object sessionMonitor = new Object();

    private Session session;
    private volatile boolean revoked;
    public boolean isRevoked(){return revoked;}
    public void invalidateRevoked(){synchronized(sessionMonitor){revoked=true;session=null;}}
    private void invalidateIfTerminal(Throwable failure){for(Throwable c=failure;c!=null;c=c.getCause()){if(c instanceof com.example.file_sync_client.file_service.error.ServiceApiException api&&(api.httpStatus()==401||api.httpStatus()==403)){invalidateRevoked();return;}}}
    private GoogleSessionSeed googleSeed;
    @Autowired(required=false) void setGoogleSeed(GoogleSessionSeed seed){this.googleSeed=seed;}
    private long generationCounter;

    @Autowired
    public AuthenticationService(
            FileServiceClient fileServiceClient,
            FileServiceProperties properties,
            Environment environment
    ) {
        this(fileServiceClient, properties, Clock.systemUTC(),
                environment.acceptsProfiles(Profiles.of("dev")));
    }

    AuthenticationService(
            FileServiceClient fileServiceClient,
            FileServiceProperties properties,
            Clock clock
    ) {
        this(fileServiceClient, properties, clock, false);
    }

    AuthenticationService(
            FileServiceClient fileServiceClient,
            FileServiceProperties properties,
            Clock clock,
            boolean devProfileActive
    ) {
        this.fileServiceClient = fileServiceClient;
        this.properties = properties;
        this.clock = clock;
        this.devProfileActive = devProfileActive;
    }

    public UserProfileResponse startSession() {
        AuthenticatedCandidate authenticated = authenticateCandidate();
        synchronized (sessionMonitor) {
            session = authenticated.session()
                    .withGeneration(++generationCounter);
            revoked=false;
        }
        return authenticated.currentUser();
    }

    private AuthenticatedCandidate authenticateCandidate() {
        validateServiceOrigin();
        AuthResponse response;
        if(googleSeed!=null) {
            response=googleSeed.take();
        } else {
            String username = requireCredential(properties.username(), "username");
            String password = requireCredential(properties.password(), "password");
            try { response = fileServiceClient.login(new LoginRequest(username, password)); }
            catch (RuntimeException failure) { invalidateIfTerminal(failure);throw new IllegalStateException("Authentication login failed"); }
        }
        Session candidate = sessionFrom(response);
        UserProfileResponse currentUser;
        try {
            currentUser = fileServiceClient.currentUser(candidate.authorizationHeader());
        } catch (RuntimeException failure) {
            invalidateIfTerminal(failure);
            throw new IllegalStateException(
                    "Authenticated identity validation failed");
        }
        if (currentUser == null || currentUser.id() == null) {
            throw new IllegalStateException(
                    "Authenticated identity validation returned no user");
        }

        return new AuthenticatedCandidate(candidate, currentUser);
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
            return refreshOrReloginLocked(requireSession())
                    .authorizationHeader();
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
            return refreshOrReloginLocked(active).authorizationContext();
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
            return refreshOrReloginLocked(active).authorizationContext();
        }
    }

    private Session refreshOrReloginLocked(Session active) {
        return refreshTokenIsValid(active)
                ? refreshLocked(active) : reloginLocked();
    }

    private Session reloginLocked() {
        AuthenticatedCandidate authenticated = authenticateCandidate();
        Session replacement = authenticated.session()
                .withGeneration(++generationCounter);
        session = replacement;
        return replacement;
    }

    private Session refreshLocked(Session active) {
        AuthResponse response;
        try {
            response = fileServiceClient.refresh(
                    new RefreshTokenRequest(active.refreshToken()));
        } catch (RuntimeException failure) {
            invalidateIfTerminal(failure);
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

    private boolean refreshTokenIsValid(Session candidate) {
        Instant refreshAt = clock.instant().plus(REFRESH_SKEW);
        return refreshAt.isBefore(candidate.refreshExpiresAt());
    }

    private void validateServiceOrigin() {
        URI origin = properties.url();
        String scheme = origin.getScheme();
        String host = origin.getHost();
        String path = origin.getPath();
        boolean structuralOrigin = !origin.isOpaque()
                && host != null
                && origin.getUserInfo() == null
                && origin.getQuery() == null
                && origin.getFragment() == null
                && (path == null || path.isBlank() || "/".equals(path));
        boolean https = structuralOrigin
                && "https".equalsIgnoreCase(scheme);
        boolean loopbackHttp = structuralOrigin
                && "http".equalsIgnoreCase(scheme)
                && devProfileActive
                && isExactLoopback(host);
        if (!https && !loopbackHttp) {
            throw new IllegalStateException(
                    "file-service.url is not a permitted origin");
        }
    }

    private boolean isExactLoopback(String host) {
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        return normalized.equals("localhost")
                || normalized.equals("127.0.0.1")
                || normalized.equals("::1");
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
                clock.instant().plusMillis(response.accessExpiresIn()),
                clock.instant().plusMillis(response.refreshExpiresIn()),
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

        private Instant refreshExpiresAt() {
            return refreshExpiresAt;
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

    private record AuthenticatedCandidate(
            Session session,
            UserProfileResponse currentUser
    ) {
    }
}
