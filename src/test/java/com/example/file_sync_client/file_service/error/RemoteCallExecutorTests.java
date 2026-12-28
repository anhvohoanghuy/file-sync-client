package com.example.file_sync_client.file_service.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.file_sync_client.file_service.AuthenticationService;
import feign.RetryableException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RemoteCallExecutorTests {

    private final AuthenticationService authenticationService =
            mock(AuthenticationService.class);

    @AfterEach
    void clearInterruption() {
        Thread.interrupted();
    }

    @Test void accountLockDoesNotRetryAndInvalidatesSession() {
        when(authenticationService.authorizationContext()).thenReturn(new AuthenticationService.AuthorizationContext("Bearer old",1));
        var calls=new AtomicInteger();
        assertThatThrownBy(()->executor().execute(RemoteCallExecutor.OperationSafety.IDEMPOTENT,authorization->{calls.incrementAndGet();throw serviceFailure(403,"ACCOUNT_LOCKED",ServiceApiException.FailureKind.PERMANENT);})).isInstanceOf(ServiceApiException.class);
        assertThat(calls).hasValue(1);
        verify(authenticationService).invalidateRevoked();
        verify(authenticationService,never()).refreshAfterAuthenticationFailure(1);
    }

    @Test
    void refreshesAndReplaysOneAuthenticationFailureWithNewAuthorization() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer old", 7));
        when(authenticationService.refreshAfterAuthenticationFailure(7))
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer new", 8));
        RemoteCallExecutor executor = executor();
        AtomicInteger calls = new AtomicInteger();

        String result = executor.execute(
                RemoteCallExecutor.OperationSafety.NON_IDEMPOTENT,
                authorization -> {
                    if (calls.getAndIncrement() == 0) {
                        throw serviceFailure(401, "UNAUTHENTICATED",
                                ServiceApiException.FailureKind.AUTHENTICATION);
                    }
                    assertThat(authorization).isEqualTo("Bearer new");
                    return "ok";
                });

        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(2);
        verify(authenticationService).refreshAfterAuthenticationFailure(7);
    }

    @Test
    void secondAuthenticationFailureEscapesWithoutARefreshLoop() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer old", 2));
        when(authenticationService.refreshAfterAuthenticationFailure(2))
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer new", 3));
        RemoteCallExecutor executor = executor();
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> executor.execute(
                RemoteCallExecutor.OperationSafety.IDEMPOTENT,
                authorization -> {
                    calls.incrementAndGet();
                    throw serviceFailure(401, "UNAUTHENTICATED",
                            ServiceApiException.FailureKind.AUTHENTICATION);
                })).isInstanceOf(ServiceApiException.class);

        assertThat(calls).hasValue(2);
        verify(authenticationService, times(1))
                .refreshAfterAuthenticationFailure(2);
    }

    @Test
    void forbiddenOnlyRefreshesForAnAuthenticationProviderCode() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer token", 4));
        RemoteCallExecutor executor = executor();

        assertThatThrownBy(() -> executor.execute(
                RemoteCallExecutor.OperationSafety.IDEMPOTENT,
                authorization -> {
                    throw serviceFailure(403, "FORBIDDEN",
                            ServiceApiException.FailureKind.AUTHENTICATION);
                })).isInstanceOf(ServiceApiException.class);

        verify(authenticationService, never())
                .refreshAfterAuthenticationFailure(4);
    }

    @Test
    void forbiddenAuthenticationCodeMayRefreshOnce() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer old", 4));
        when(authenticationService.refreshAfterAuthenticationFailure(4))
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer new", 5));
        AtomicInteger calls = new AtomicInteger();

        String result = executor().execute(
                RemoteCallExecutor.OperationSafety.NON_IDEMPOTENT,
                authorization -> {
                    if (calls.getAndIncrement() == 0) {
                        throw serviceFailure(403, "TOKEN_EXPIRED",
                                ServiceApiException.FailureKind.AUTHENTICATION);
                    }
                    return authorization;
                });

        assertThat(result).isEqualTo("Bearer new");
        assertThat(calls).hasValue(2);
    }

    @Test
    void retriesTransientIdempotentCallsAtMostThreeTotalAttempts() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer token", 1));
        AtomicInteger delays = new AtomicInteger();
        RemoteCallExecutor executor = new RemoteCallExecutor(
                authenticationService, ignored -> delays.incrementAndGet());
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> executor.execute(
                RemoteCallExecutor.OperationSafety.IDEMPOTENT,
                authorization -> {
                    calls.incrementAndGet();
                    throw serviceFailure(503, "UNAVAILABLE",
                            ServiceApiException.FailureKind.TRANSIENT);
                })).isInstanceOf(ServiceApiException.class);

        assertThat(calls).hasValue(3);
        assertThat(delays).hasValue(2);
    }

    @Test
    void transportFailureIsUnknownAndSingleAttemptForNonIdempotentCall() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer token", 1));
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> executor().execute(
                RemoteCallExecutor.OperationSafety.NON_IDEMPOTENT,
                authorization -> {
                    calls.incrementAndGet();
                    throw new IOException("response lost");
                }))
                .isInstanceOf(RemoteCallExecutor.RemoteCallException.class)
                .extracting(failure -> ((RemoteCallExecutor.RemoteCallException)
                        failure).outcome())
                .isEqualTo(RemoteCallExecutor.Outcome.UNKNOWN);

        assertThat(calls).hasValue(1);
    }

    @Test
    void retryableFeignFailureUsesTheSameIdempotentAttemptCeiling() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer token", 1));
        RetryableException retryable = mock(RetryableException.class);
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> executor().execute(
                RemoteCallExecutor.OperationSafety.IDEMPOTENT,
                authorization -> {
                    calls.incrementAndGet();
                    throw retryable;
                })).isInstanceOf(RemoteCallExecutor.RemoteCallException.class);

        assertThat(calls).hasValue(3);
    }

    @Test
    void validationNotFoundPermanentAndCleanupNeverRetry() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer token", 1));
        for (ServiceApiException.FailureKind kind : new ServiceApiException.FailureKind[]{
                ServiceApiException.FailureKind.VALIDATION_OR_CONFLICT,
                ServiceApiException.FailureKind.NOT_FOUND,
                ServiceApiException.FailureKind.PERMANENT,
                ServiceApiException.FailureKind.TRANSIENT
        }) {
            AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> executor().execute(
                    RemoteCallExecutor.OperationSafety.BEST_EFFORT_CLEANUP,
                    authorization -> {
                        calls.incrementAndGet();
                        throw serviceFailure(500, "FAIL", kind);
                    })).isInstanceOf(ServiceApiException.class);
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    void terminalHttpCategoriesExecuteOnceEvenInIdempotentMode() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer token", 1));
        for (ServiceApiException.FailureKind kind : new ServiceApiException.FailureKind[]{
                ServiceApiException.FailureKind.VALIDATION_OR_CONFLICT,
                ServiceApiException.FailureKind.NOT_FOUND,
                ServiceApiException.FailureKind.PERMANENT
        }) {
            AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> executor().execute(
                    RemoteCallExecutor.OperationSafety.IDEMPOTENT,
                    authorization -> {
                        calls.incrementAndGet();
                        throw serviceFailure(400, "FAIL", kind);
                    })).isInstanceOf(ServiceApiException.class);
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    void interruptionStopsRetryAndPreservesInterruptFlag() {
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer token", 1));
        RemoteCallExecutor executor = new RemoteCallExecutor(
                authenticationService,
                ignored -> {
                    throw new InterruptedException("stop");
                });
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> executor.execute(
                RemoteCallExecutor.OperationSafety.IDEMPOTENT,
                authorization -> {
                    calls.incrementAndGet();
                    throw new IOException("offline");
                })).isInstanceOf(RemoteCallExecutor.RemoteCallException.class);

        assertThat(calls).hasValue(1);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    private RemoteCallExecutor executor() {
        return new RemoteCallExecutor(authenticationService, ignored -> { });
    }

    private ServiceApiException serviceFailure(
            int status,
            String code,
            ServiceApiException.FailureKind kind
    ) {
        return new ServiceApiException(status, code, "safe", kind);
    }
}
