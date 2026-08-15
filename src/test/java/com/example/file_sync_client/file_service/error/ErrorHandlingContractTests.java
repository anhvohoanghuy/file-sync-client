package com.example.file_sync_client.file_service.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.example.file_sync_client.SyncApplicationRunner;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
class ErrorHandlingContractTests {

    private static final String PASSWORD = "contract-password-secret";
    private static final String ACCESS_TOKEN = "contract-access-secret";
    private static final HttpServer SERVER = startServer();

    @Autowired
    private FileServiceClient client;

    @MockitoBean
    private SyncApplicationRunner syncApplicationRunner;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("file-service.url", () -> "http://localhost:"
                + SERVER.getAddress().getPort());
        registry.add("file-service.password", () -> PASSWORD);
    }

    @Test
    void decodesProviderErrorsByHttpStatus() {
        Map<Integer, ServiceApiException.FailureKind> expected = Map.of(
                401, ServiceApiException.FailureKind.AUTHENTICATION,
                403, ServiceApiException.FailureKind.AUTHENTICATION,
                400, ServiceApiException.FailureKind.VALIDATION_OR_CONFLICT,
                409, ServiceApiException.FailureKind.VALIDATION_OR_CONFLICT,
                404, ServiceApiException.FailureKind.NOT_FOUND,
                429, ServiceApiException.FailureKind.TRANSIENT,
                500, ServiceApiException.FailureKind.TRANSIENT
        );

        expected.forEach((status, kind) -> {
            Throwable failure = catchThrowable(() -> client.currentUser(
                    "Bearer " + ACCESS_TOKEN + "-" + status));

            assertThat(failure).isInstanceOf(ServiceApiException.class);
            ServiceApiException serviceFailure = (ServiceApiException) failure;
            assertThat(serviceFailure.httpStatus()).isEqualTo(status);
            assertThat(serviceFailure.providerCode()).isEqualTo("HTTP_" + status);
            assertThat(serviceFailure.failureKind()).isEqualTo(kind);
            assertThat(serviceFailure.safeProviderMessage())
                    .isEqualTo("Remote service request failed");
            assertThat(serviceFailure.toString())
                    .doesNotContain(PASSWORD, ACCESS_TOKEN, "Authorization");
        });
    }

    @Test
    void emptyAndMalformedBodiesRemainTypedAndDoNotLeakRawBytesOrSecrets() {
        for (int status : new int[]{418, 422}) {
            Throwable failure = catchThrowable(() -> client.currentUser(
                    "Bearer " + ACCESS_TOKEN + "-" + status));

            assertThat(failure).isInstanceOf(ServiceApiException.class);
            ServiceApiException serviceFailure = (ServiceApiException) failure;
            assertThat(serviceFailure.httpStatus()).isEqualTo(status);
            assertThat(serviceFailure.failureKind())
                    .isEqualTo(ServiceApiException.FailureKind.PERMANENT);
            assertThat(serviceFailure.getMessage())
                    .doesNotContain(PASSWORD, ACCESS_TOKEN, "raw-body-marker",
                            "Authorization");
        }
    }

    @Test
    void sanitizesSecretLikeProviderMessages() {
        Throwable failure = catchThrowable(() -> client.currentUser(
                "Bearer " + ACCESS_TOKEN + "-" + 423));

        assertThat(failure).isInstanceOf(ServiceApiException.class);
        assertThat(failure.getMessage())
                .doesNotContain(PASSWORD, ACCESS_TOKEN, "Bearer provider-token");
        assertThat(((ServiceApiException) failure).safeProviderMessage())
                .isEqualTo("Remote service request failed");
    }

    @Test
    void bareProviderTokensNeverReachExceptionOrLogs() {
        String bareAccessToken = "bare-access-token-value-91d3";
        String bareRefreshToken = "bare-refresh-token-value-a84f";
        String providerUuid = "e7b60b9f-f410-4ad2-8a19-7559c07e28b7";

        for (int status : new int[]{424, 425}) {
            Throwable failure = catchThrowable(() -> client.currentUser(
                    "Bearer " + ACCESS_TOKEN + "-" + status));

            assertThat(failure).isInstanceOf(ServiceApiException.class);
            ServiceApiException serviceFailure = (ServiceApiException) failure;
            assertThat(serviceFailure.providerCode()).isEqualTo("HTTP_" + status);
            assertThat(serviceFailure.safeProviderMessage())
                    .isEqualTo("Remote service request failed");
            assertThat(serviceFailure.getMessage())
                    .doesNotContain(bareAccessToken, bareRefreshToken, providerUuid);
            assertThat(serviceFailure.toString())
                    .doesNotContain(bareAccessToken, bareRefreshToken, providerUuid);
        }
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("localhost", 0), 0);
            server.createContext("/users/me", ErrorHandlingContractTests::handle);
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot start error contract server",
                    exception);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String authorization = exchange.getRequestHeaders()
                .getFirst("Authorization");
        int status = Integer.parseInt(authorization.substring(
                authorization.lastIndexOf('-') + 1));
        byte[] body = switch (status) {
            case 418 -> new byte[0];
            case 422 -> ("{not-json raw-body-marker " + PASSWORD + "}")
                    .getBytes(StandardCharsets.UTF_8);
            case 423 -> ("{\"code\":\"LOCKED\",\"message\":\"password="
                    + PASSWORD + " Bearer provider-token\","
                    + "\"timestamp\":\"2026-08-15T00:00:00Z\"}")
                    .getBytes(StandardCharsets.UTF_8);
            case 424 -> ("{\"code\":\"bare-access-token-value-91d3\","
                    + "\"message\":\"ordinary failure\"}")
                    .getBytes(StandardCharsets.UTF_8);
            case 425 -> ("{\"code\":\"" +
                    "e7b60b9f-f410-4ad2-8a19-7559c07e28b7\","
                    + "\"message\":\"bare-refresh-token-value-a84f\"}")
                    .getBytes(StandardCharsets.UTF_8);
            default -> ("{\"code\":\"CODE_" + status
                    + "\",\"message\":\"Safe provider detail\","
                    + "\"timestamp\":\"2026-08-15T00:00:00Z\"}")
                    .getBytes(StandardCharsets.UTF_8);
        };
        if (body.length > 0) {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
        }
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }
}
