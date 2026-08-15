package com.example.file_sync_client.file_service.error;

import com.example.file_sync_client.config.FileServiceProperties;
import feign.Response;
import feign.codec.ErrorDecoder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Converts untrusted provider failures into bounded, secret-safe metadata. */
public final class FileServiceErrorDecoder implements ErrorDecoder {

    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final String FALLBACK_MESSAGE = "Remote service request failed";
    private static final Set<String> ALLOWED_PROVIDER_CODES = Set.of(
            "UNAUTHENTICATED",
            "TOKEN_EXPIRED",
            "ACCESS_TOKEN_EXPIRED",
            "JWT_EXPIRED",
            "INVALID_TOKEN"
    );

    private final ObjectMapper objectMapper;

    public FileServiceErrorDecoder(
            ObjectMapper objectMapper,
            FileServiceProperties properties
    ) {
        this.objectMapper = objectMapper;
    }

    @Override
    public Exception decode(String methodKey, Response response) {
        int status = response.status();
        ParsedError parsed = parseKnownFields(response);
        String code = sanitizeCode(parsed.code(), status);
        return new ServiceApiException(
                status, code, FALLBACK_MESSAGE, classify(status));
    }

    private ParsedError parseKnownFields(Response response) {
        if (response.body() == null) {
            return ParsedError.EMPTY;
        }
        Integer length = response.body().length();
        if (length != null && (length == 0 || length > MAX_BODY_BYTES)) {
            return ParsedError.EMPTY;
        }
        try (InputStream input = response.body().asInputStream()) {
            byte[] bounded = input.readNBytes(MAX_BODY_BYTES + 1);
            if (bounded.length > MAX_BODY_BYTES) {
                return ParsedError.EMPTY;
            }
            JsonNode root = objectMapper.readTree(
                    new String(bounded, StandardCharsets.UTF_8));
            if (root == null || !root.isObject()) {
                return ParsedError.EMPTY;
            }
            return new ParsedError(text(root, "code"), text(root, "message"));
        } catch (IOException | RuntimeException ignored) {
            return ParsedError.EMPTY;
        }
    }

    private String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        return value != null && value.isString() ? value.asString() : null;
    }

    private String sanitizeCode(String candidate, int status) {
        if (candidate == null || candidate.isBlank()) {
            return "HTTP_" + status;
        }
        String normalized = candidate.toUpperCase(Locale.ROOT);
        return ALLOWED_PROVIDER_CODES.contains(normalized)
                ? normalized : "HTTP_" + status;
    }

    private ServiceApiException.FailureKind classify(int status) {
        if (status == 401 || status == 403) {
            return ServiceApiException.FailureKind.AUTHENTICATION;
        }
        if (status == 400 || status == 409) {
            return ServiceApiException.FailureKind.VALIDATION_OR_CONFLICT;
        }
        if (status == 404) {
            return ServiceApiException.FailureKind.NOT_FOUND;
        }
        if (status == 408 || status == 429 || status >= 500) {
            return ServiceApiException.FailureKind.TRANSIENT;
        }
        return ServiceApiException.FailureKind.PERMANENT;
    }

    private record ParsedError(String code, String message) {
        private static final ParsedError EMPTY = new ParsedError(null, null);
    }
}
