package com.example.file_sync_client.file_service.error;

import com.example.file_sync_client.file_service.AuthenticationService;
import com.example.file_sync_client.file_service.AuthenticationService.AuthorizationContext;
import feign.RetryableException;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Executes protected remote calls under an explicit replay-safety policy. */
@Service
public final class RemoteCallExecutor {

    private static final int MAX_IDEMPOTENT_ATTEMPTS = 3;
    private static final long BASE_DELAY_MILLIS = 100;
    private static final Set<String> AUTHENTICATION_CODES = Set.of(
            "UNAUTHENTICATED",
            "TOKEN_EXPIRED",
            "ACCESS_TOKEN_EXPIRED",
            "JWT_EXPIRED",
            "INVALID_TOKEN"
    );

    private final AuthenticationService authenticationService;
    private final DelayStrategy delayStrategy;

    @Autowired
    public RemoteCallExecutor(AuthenticationService authenticationService) {
        this(authenticationService, Thread::sleep);
    }

    RemoteCallExecutor(
            AuthenticationService authenticationService,
            DelayStrategy delayStrategy
    ) {
        this.authenticationService = authenticationService;
        this.delayStrategy = delayStrategy;
    }

    public <T> T execute(
            OperationSafety safety,
            AuthenticatedCall<T> call
    ) {
        AuthorizationContext authorization =
                authenticationService.authorizationContext();
        boolean authenticationReplayed = false;
        int attempts = 0;

        while (true) {
            attempts++;
            try {
                return call.invoke(authorization.authorizationHeader());
            } catch (ServiceApiException failure) {
                if("ACCOUNT_LOCKED".equalsIgnoreCase(failure.providerCode())){authenticationService.invalidateRevoked();throw failure;}
                if (canReplayAuthentication(
                        failure, safety, authenticationReplayed, attempts)) {
                    authorization = authenticationService
                            .refreshAfterAuthenticationFailure(
                                    authorization.generation());
                    authenticationReplayed = true;
                    continue;
                }
                if (canRetryTransient(failure, safety, attempts)) {
                    delayBeforeRetry(attempts);
                    authorization = authenticationService.authorizationContext();
                    continue;
                }
                if(authenticationReplayed&&failure.httpStatus()==401)authenticationService.invalidateRevoked();
                throw failure;
            } catch (Exception failure) {
                if (!isTransportFailure(failure)) {
                    throw new RemoteCallException(
                            Outcome.TERMINAL, attempts, failure);
                }
                if (safety == OperationSafety.IDEMPOTENT
                        && attempts < MAX_IDEMPOTENT_ATTEMPTS) {
                    delayBeforeRetry(attempts);
                    authorization = authenticationService.authorizationContext();
                    continue;
                }
                Outcome outcome = safety == OperationSafety.NON_IDEMPOTENT
                        ? Outcome.UNKNOWN : Outcome.TERMINAL;
                throw new RemoteCallException(outcome, attempts, failure);
            }
        }
    }

    private boolean canReplayAuthentication(
            ServiceApiException failure,
            OperationSafety safety,
            boolean alreadyReplayed,
            int attempts
    ) {
        if (safety == OperationSafety.BEST_EFFORT_CLEANUP
                || alreadyReplayed || attempts >= MAX_IDEMPOTENT_ATTEMPTS
                || failure.failureKind()
                != ServiceApiException.FailureKind.AUTHENTICATION) {
            return false;
        }
        if (failure.httpStatus() == 401) {
            return true;
        }
        return failure.httpStatus() == 403
                && failure.providerCode() != null
                && AUTHENTICATION_CODES.contains(
                        failure.providerCode().toUpperCase(Locale.ROOT));
    }

    private boolean canRetryTransient(
            ServiceApiException failure,
            OperationSafety safety,
            int attempts
    ) {
        return safety == OperationSafety.IDEMPOTENT
                && attempts < MAX_IDEMPOTENT_ATTEMPTS
                && failure.failureKind()
                == ServiceApiException.FailureKind.TRANSIENT;
    }

    private boolean isTransportFailure(Exception failure) {
        Throwable candidate = failure;
        while (candidate != null) {
            if (candidate instanceof RetryableException
                    || candidate instanceof IOException) {
                return true;
            }
            candidate = candidate.getCause();
        }
        return false;
    }

    private void delayBeforeRetry(int completedAttempts) {
        try {
            delayStrategy.delay(BASE_DELAY_MILLIS << (completedAttempts - 1));
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new RemoteCallException(
                    Outcome.TERMINAL, completedAttempts, interruption);
        }
    }

    public enum OperationSafety {
        IDEMPOTENT,
        NON_IDEMPOTENT,
        BEST_EFFORT_CLEANUP
    }

    public enum Outcome {
        TERMINAL,
        UNKNOWN
    }

    @FunctionalInterface
    public interface AuthenticatedCall<T> {
        T invoke(String authorization) throws Exception;
    }

    @FunctionalInterface
    interface DelayStrategy {
        void delay(long millis) throws InterruptedException;
    }

    public static final class RemoteCallException extends RuntimeException {
        private final Outcome outcome;
        private final int attempts;

        private RemoteCallException(
                Outcome outcome,
                int attempts,
                Throwable cause
        ) {
            super("Remote call ended [outcome=" + outcome
                    + ", attempts=" + attempts + "]", cause);
            this.outcome = outcome;
            this.attempts = attempts;
        }

        public Outcome outcome() {
            return outcome;
        }

        public int attempts() {
            return attempts;
        }
    }
}
