package com.example.file_sync_client.file_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.AuthContracts.AuthResponse;
import com.example.file_sync_client.file_service.dto.AuthContracts.LoginRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.RefreshTokenRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.UserProfileResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class AuthenticationServiceTests {

    private static final Instant NOW = Instant.parse("2026-08-15T00:00:00Z");
    private static final String USERNAME = "sync-agent";
    private static final String PASSWORD = "configured-password";

    @Test void terminalRefreshDenialRevokesLocalSession() {
        FileServiceClient client=authenticatedClient(120);
        when(client.refresh(new RefreshTokenRequest("refresh-1"))).thenThrow(new com.example.file_sync_client.file_service.error.ServiceApiException(401,"REFRESH_TOKEN_REVOKED","Revoked",com.example.file_sync_client.file_service.error.ServiceApiException.FailureKind.AUTHENTICATION));
        AuthenticationService service=service(client,new MutableClock(NOW));service.startSession();
        assertThatThrownBy(service::refresh).isInstanceOf(IllegalStateException.class);
        assertThat(service.isRevoked()).isTrue();
        assertThatThrownBy(service::authorizationHeader).isInstanceOf(IllegalStateException.class);
        verify(client,times(1)).refresh(new RefreshTokenRequest("refresh-1"));
    }

    @Test
    void refreshesAtSkewBoundaryAndRotatesCompleteTokenPair() {
        FileServiceClient client = authenticatedClient(120);
        when(client.refresh(new RefreshTokenRequest("refresh-1")))
                .thenReturn(tokens("access-2", "refresh-2", 300));
        MutableClock clock = new MutableClock(NOW);
        AuthenticationService service = service(client, clock);
        service.startSession();

        clock.advance(Duration.ofSeconds(89));
        assertThat(service.authorizationHeader()).isEqualTo("Bearer access-1");

        clock.advance(Duration.ofSeconds(1));
        assertThat(service.authorizationHeader()).isEqualTo("Bearer access-2");
        service.logout();

        verify(client).refresh(new RefreshTokenRequest("refresh-1"));
        verify(client).logout(new RefreshTokenRequest("refresh-2"));
    }

    @Test
    void concurrentCallersShareOneRefreshTransition() throws Exception {
        FileServiceClient client = authenticatedClient(10);
        when(client.refresh(new RefreshTokenRequest("refresh-1")))
                .thenReturn(tokens("access-2", "refresh-2", 300));
        AuthenticationService service = service(client, new MutableClock(NOW));
        service.startSession();

        int callerCount = 12;
        ExecutorService executor = Executors.newFixedThreadPool(callerCount);
        CountDownLatch ready = new CountDownLatch(callerCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<String>> calls = new ArrayList<>();
        for (int index = 0; index < callerCount; index++) {
            calls.add(() -> {
                ready.countDown();
                start.await();
                return service.authorizationHeader();
            });
        }

        try {
            List<Future<String>> results = calls.stream()
                    .map(executor::submit)
                    .toList();
            ready.await();
            start.countDown();
            for (Future<String> result : results) {
                assertThat(result.get()).isEqualTo("Bearer access-2");
            }
        } finally {
            executor.shutdownNow();
        }

        verify(client, times(1))
                .refresh(new RefreshTokenRequest("refresh-1"));
    }

    @Test
    void failedLogoutIsBestEffortAndAlwaysClearsSession() {
        FileServiceClient client = authenticatedClient(300);
        when(client.logout(any())).thenThrow(new IllegalStateException("offline"));
        AuthenticationService service = service(client, new MutableClock(NOW));
        service.startSession();

        assertThatCode(service::logout).doesNotThrowAnyException();
        assertThatThrownBy(service::authorizationHeader)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No authenticated session is active");
        assertThatCode(service::logout).doesNotThrowAnyException();

        verify(client, times(1)).logout(new RefreshTokenRequest("refresh-1"));
    }

    @Test
    void staleAuthenticationFailureReusesAlreadyAdvancedGeneration() {
        FileServiceClient client = authenticatedClient(300);
        when(client.refresh(new RefreshTokenRequest("refresh-1")))
                .thenReturn(tokens("access-2", "refresh-2", 300));
        AuthenticationService service = service(client, new MutableClock(NOW));
        service.startSession();
        AuthenticationService.AuthorizationContext failedRequest =
                service.authorizationContext();

        assertThat(service.refreshAfterAuthenticationFailure(
                failedRequest.generation()).authorizationHeader())
                .isEqualTo("Bearer access-2");
        assertThat(service.refreshAfterAuthenticationFailure(
                failedRequest.generation()).authorizationHeader())
                .isEqualTo("Bearer access-2");

        verify(client, times(1)).refresh(new RefreshTokenRequest("refresh-1"));
    }

    @Test
    void rejectsUnsafeServiceOriginsBeforeLogin() {
        List<String> unsafeOrigins = List.of(
                "http://files.example.com",
                "ftp://localhost",
                "https://user:password@files.example.com",
                "https://files.example.com?token=value",
                "https://files.example.com#fragment"
        );

        for (String origin : unsafeOrigins) {
            FileServiceClient client = mock(FileServiceClient.class);
            AuthenticationService service = new AuthenticationService(
                    client,
                    new FileServiceProperties(
                            origin, USERNAME, PASSWORD, "device-1"),
                    new MutableClock(NOW),
                    false);

            assertThatThrownBy(service::startSession)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("file-service.url is not a permitted origin");
            verifyNoInteractions(client);
        }

        FileServiceClient loopbackClient = authenticatedClient(300);
        AuthenticationService loopback = new AuthenticationService(
                loopbackClient,
                new FileServiceProperties(
                        "http://127.0.0.1:8080", USERNAME, PASSWORD, "device-1"),
                new MutableClock(NOW),
                true);
        assertThatCode(loopback::startSession).doesNotThrowAnyException();
    }

    @Test
    void refreshExpiryBoundaryRelogsInsteadOfRefreshing() {
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.login(new LoginRequest(USERNAME, PASSWORD)))
                .thenReturn(tokens("access-1", "refresh-1", 30, 30))
                .thenReturn(tokens("access-2", "refresh-2", 300, 3600));
        when(client.currentUser(any())).thenReturn(profile());
        AuthenticationService service = service(client, new MutableClock(NOW));
        service.startSession();

        assertThat(service.authorizationHeader()).isEqualTo("Bearer access-2");

        verify(client, times(2)).login(new LoginRequest(USERNAME, PASSWORD));
        verify(client).currentUser("Bearer access-2");
        verify(client, times(0)).refresh(any());
    }

    @Test
    void concurrentExpiredRefreshCallersShareOneReloginGeneration()
            throws Exception {
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.login(new LoginRequest(USERNAME, PASSWORD)))
                .thenReturn(tokens("access-1", "refresh-1", 30, 30))
                .thenReturn(tokens("access-2", "refresh-2", 300, 3600));
        when(client.currentUser(any())).thenReturn(profile());
        AuthenticationService service = service(client, new MutableClock(NOW));
        service.startSession();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<AuthenticationService.AuthorizationContext>> calls =
                new ArrayList<>();
        try {
            for (int index = 0; index < 8; index++) {
                calls.add(executor.submit(() -> {
                    start.await();
                    return service.authorizationContext();
                }));
            }
            start.countDown();
            for (Future<AuthenticationService.AuthorizationContext> call : calls) {
                AuthenticationService.AuthorizationContext result = call.get();
                assertThat(result.authorizationHeader())
                        .isEqualTo("Bearer access-2");
                assertThat(result.generation()).isEqualTo(2);
            }
        } finally {
            executor.shutdownNow();
        }

        verify(client, times(2)).login(new LoginRequest(USERNAME, PASSWORD));
        verify(client, times(0)).refresh(any());
    }

    @Test
    void failedReloginPublishesNoPartialSessionOrSecrets() {
        String access = "access-secret-value";
        String refresh = "refresh-secret-value";
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.login(new LoginRequest(USERNAME, PASSWORD)))
                .thenReturn(tokens(access, refresh, 30, 30))
                .thenThrow(new IllegalStateException(
                        USERNAME + " " + PASSWORD + " " + access + " " + refresh));
        when(client.currentUser("Bearer " + access)).thenReturn(profile());
        AuthenticationService service = service(client, new MutableClock(NOW));
        service.startSession();

        Throwable failure = catchThrowable(service::authorizationContext);

        assertThat(failure).isInstanceOf(IllegalStateException.class)
                .hasMessage("Authentication login failed");
        assertThat(failure.toString())
                .doesNotContain(USERNAME, PASSWORD, access, refresh);
        verify(client, times(1)).currentUser(any());
        verify(client, times(0)).refresh(any());
    }

    private AuthenticationService service(
            FileServiceClient client,
            Clock clock
    ) {
        return new AuthenticationService(
                client,
                new FileServiceProperties(USERNAME, PASSWORD, "device-1"),
                clock
        );
    }

    private FileServiceClient authenticatedClient(long accessExpiresIn) {
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.login(new LoginRequest(USERNAME, PASSWORD)))
                .thenReturn(tokens("access-1", "refresh-1", accessExpiresIn));
        when(client.currentUser("Bearer access-1"))
                .thenReturn(new UserProfileResponse(
                        UUID.randomUUID(),
                        "Sync Agent",
                        "sync@example.com",
                        true,
                        NOW,
                        Set.of("USER")
                ));
        when(client.logout(any())).thenReturn(ResponseEntity.noContent().build());
        return client;
    }

    private AuthResponse tokens(
            String accessToken,
            String refreshToken,
            long accessExpiresIn
    ) {
        return new AuthResponse(
                accessToken,
                refreshToken,
                "Bearer",
                Duration.ofSeconds(accessExpiresIn).toMillis(),
                3600000
        );
    }

    private AuthResponse tokens(
            String accessToken,
            String refreshToken,
            long accessExpiresIn,
            long refreshExpiresIn
    ) {
        return new AuthResponse(
                accessToken, refreshToken, "Bearer",
                Duration.ofSeconds(accessExpiresIn).toMillis(), Duration.ofSeconds(refreshExpiresIn).toMillis());
    }

    private UserProfileResponse profile() {
        return new UserProfileResponse(
                UUID.randomUUID(), "Sync Agent", "sync@example.com",
                true, NOW, Set.of("USER"));
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
