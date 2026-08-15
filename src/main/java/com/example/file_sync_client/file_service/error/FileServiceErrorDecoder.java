package com.example.file_sync_client.file_service.error;

import com.example.file_sync_client.config.FileServiceProperties;
import feign.Response;
import feign.codec.ErrorDecoder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Converts untrusted provider failures into bounded, secret-safe metadata. */
public final class FileServiceErrorDecoder implements ErrorDecoder {

    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final int MAX_CODE_CHARS = 64;
    private static final int MAX_MESSAGE_CHARS = 256;
    private static final String FALLBACK_MESSAGE = "Remote service request failed";
    private static final Pattern BEARER_TOKEN = Pattern.compile(
            "(?i)\\bbearer\\s+[^\\s,;]+"
    );
    private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
            "(?i)\\b(password|refresh[_ -]?token|access[_ -]?token)"
                    + "\\s*[:=]\\s*[^\\s,;]+"
    );
    private static final Pattern SAFE_CODE = Pattern.compile("[A-Za-z0-9_-]+");

    private final ObjectMapper objectMapper;
    private final String configuredUsername;
    private final String configuredPassword;

    public FileServiceErrorDecoder(
            ObjectMapper objectMapper,
            FileServiceProperties properties
    ) {
        this.objectMapper = objectMapper;
        this.configuredUsername = properties.username();
        this.configuredPassword = properties.password();
    }

    @Override
    public Exception decode(String methodKey, Response response) {
        int status = response.status();
        ParsedError parsed = parseKnownFields(response);
        String code = sanitizeCode(parsed.code(), status);
        String message = sanitizeMessage(parsed.message());
        return new ServiceApiException(status, code, message, classify(status));
    }

    private ParsedError parseKnownFields(Response response) {
        if (response.body() == null || response.body().length() == 0) {
            return ParsedError.EMPTY;
        }
        long length = response.body().length();
        if (length < 0 || length > MAX_BODY_BYTES) {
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
        if (candidate == null || candidate.isBlank()
                || candidate.length() > MAX_CODE_CHARS
                || !SAFE_CODE.matcher(candidate).matches()) {
            return "HTTP_" + status;
        }
        return candidate.toUpperCase(Locale.ROOT);
    }

    private String sanitizeMessage(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return FALLBACK_MESSAGE;
        }
        String safe = candidate.replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", "?")
                .replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        safe = BEARER_TOKEN.matcher(safe).replaceAll("[REDACTED]");
        safe = SECRET_ASSIGNMENT.matcher(safe).replaceAll("$1=[REDACTED]");
        safe = redactConfiguredValue(safe, configuredUsername);
        safe = redactConfiguredValue(safe, configuredPassword);
        if (safe.length() > MAX_MESSAGE_CHARS) {
            safe = safe.substring(0, MAX_MESSAGE_CHARS) + "...";
        }
        return safe;
    }

    private String redactConfiguredValue(String text, String secret) {
        if (secret == null || secret.isBlank()) {
            return text;
        }
        return text.replace(secret, "[REDACTED]");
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
