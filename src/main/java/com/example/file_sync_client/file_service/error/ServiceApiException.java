package com.example.file_sync_client.file_service.error;

/** Safe typed representation of a non-success response from file-sync-service. */
public final class ServiceApiException extends RuntimeException {

    public enum FailureKind {
        AUTHENTICATION,
        VALIDATION_OR_CONFLICT,
        NOT_FOUND,
        TRANSIENT,
        PERMANENT
    }

    private final int httpStatus;
    private final String providerCode;
    private final String safeProviderMessage;
    private final FailureKind failureKind;

    public ServiceApiException(
            int httpStatus,
            String providerCode,
            String safeProviderMessage,
            FailureKind failureKind
    ) {
        super("File service request failed [status=" + httpStatus
                + ", code=" + providerCode + ", kind=" + failureKind
                + "]: " + safeProviderMessage);
        this.httpStatus = httpStatus;
        this.providerCode = providerCode;
        this.safeProviderMessage = safeProviderMessage;
        this.failureKind = failureKind;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String providerCode() {
        return providerCode;
    }

    public String safeProviderMessage() {
        return safeProviderMessage;
    }

    public FailureKind failureKind() {
        return failureKind;
    }
}
