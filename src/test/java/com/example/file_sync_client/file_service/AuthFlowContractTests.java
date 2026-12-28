package com.example.file_sync_client.file_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.AuthContracts;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("dev")
class AuthFlowContractTests {

    private static final String USERNAME = "sync-agent";
    private static final String PASSWORD = "password-that-must-stay-secret";
    private static final String ACCESS_TOKEN = "access-token-that-must-stay-secret";
    private static final String REFRESH_TOKEN = "refresh-token-that-must-stay-secret";
    private static final List<CapturedRequest> REQUESTS =
            new CopyOnWriteArrayList<>();
    private static final HttpServer SERVER = startServer();

    @Autowired
    private AuthenticationService authenticationService;

    @Autowired
    private FileServiceClient fileServiceClient;

    @Autowired
    private FileServiceProperties fileServiceProperties;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("file-service.url", () -> "http://localhost:"
                + SERVER.getAddress().getPort());
        registry.add("file-service.username", () -> USERNAME);
        registry.add("file-service.password", () -> PASSWORD);
    }

    @BeforeEach
    void clearRequests() {
        REQUESTS.clear();
        authenticationService.logout();
        REQUESTS.clear();
    }

    @Test
    void logsInAndValidatesCurrentUser() throws Exception {
        CapturingAppender appender = new CapturingAppender();
        org.apache.logging.log4j.core.Logger logger =
                (org.apache.logging.log4j.core.Logger) LogManager.getLogger(
                        AuthenticationService.class);
        logger.addAppender(appender);
        appender.start();

        try {
            AuthContracts.UserProfileResponse user =
                    authenticationService.startSession();

            assertThat(user.name()).isEqualTo("Sync Agent");
            assertThat(authenticationService.authorizationHeader())
                    .isEqualTo("Bearer " + ACCESS_TOKEN);
            assertThat(REQUESTS).extracting(CapturedRequest::method)
                    .containsExactly("POST", "GET");
            assertThat(REQUESTS).extracting(CapturedRequest::path)
                    .containsExactly("/auth/login", "/users/me");

            assertThat(bodyText(REQUESTS.get(0)))
                    .isEqualTo("{\"username\":\"" + USERNAME
                            + "\",\"password\":\"" + PASSWORD + "\"}");
            assertThat(REQUESTS.get(1).authorization())
                    .isEqualTo("Bearer " + ACCESS_TOKEN);

            String observableText = appender.messages() + " "
                    + authenticationService + " " + fileServiceProperties;
            assertThat(observableText)
                    .doesNotContain(PASSWORD, ACCESS_TOKEN, REFRESH_TOKEN);
        } finally {
            logger.removeAppender(appender);
            appender.stop();
        }
    }

    @Test
    void refreshAndLogoutUseExactRoutesAndBodies() throws Exception {
        fileServiceClient.refresh(
                new AuthContracts.RefreshTokenRequest("refresh-input"));
        fileServiceClient.logout(
                new AuthContracts.RefreshTokenRequest("logout-input"));

        assertThat(REQUESTS).extracting(CapturedRequest::method)
                .containsExactly("POST", "POST");
        assertThat(REQUESTS).extracting(CapturedRequest::path)
                .containsExactly("/auth/refresh", "/auth/logout");
        assertThat(bodyText(REQUESTS.get(0)))
                .isEqualTo("{\"refreshToken\":\"refresh-input\"}");
        assertThat(bodyText(REQUESTS.get(1)))
                .isEqualTo("{\"refreshToken\":\"logout-input\"}");
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", AuthFlowContractTests::handle);
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot start auth contract server",
                    exception);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        byte[] requestBody = exchange.getRequestBody().readAllBytes();
        String path = exchange.getRequestURI().getPath();
        REQUESTS.add(new CapturedRequest(
                exchange.getRequestMethod(),
                path,
                exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION),
                requestBody
        ));

        if ("/auth/logout".equals(path)) {
            exchange.sendResponseHeaders(HttpStatus.NO_CONTENT.value(), -1);
            exchange.close();
            return;
        }

        String response = switch (path) {
            case "/auth/login" -> """
                    {"accessToken":"%s","refreshToken":"%s",\
                    "tokenType":"Bearer","accessExpiresIn":300000,\
                    "refreshExpiresIn":3600000}
                    """.formatted(ACCESS_TOKEN, REFRESH_TOKEN);
            case "/auth/refresh" -> """
                    {"accessToken":"replacement-access",\
                    "refreshToken":"replacement-refresh",\
                    "tokenType":"Bearer","accessExpiresIn":300000,\
                    "refreshExpiresIn":3600000}
                    """;
            case "/users/me" -> """
                    {"id":"00000000-0000-0000-0000-000000000001",\
                    "name":"Sync Agent","email":"sync@example.com",\
                    "emailVerified":true,"emailVerifiedAt":"2026-08-15T00:00:00Z",\
                    "roles":["USER"]}
                    """;
            default -> throw new AssertionError("Unexpected request path: " + path);
        };

        byte[] responseBody = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE,
                "application/json");
        exchange.sendResponseHeaders(HttpStatus.OK.value(), responseBody.length);
        exchange.getResponseBody().write(responseBody);
        exchange.close();
    }

    private static String bodyText(CapturedRequest request) {
        return new String(request.body(), StandardCharsets.UTF_8);
    }

    private record CapturedRequest(
            String method,
            String path,
            String authorization,
            byte[] body
    ) {
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new CopyOnWriteArrayList<>();

        private CapturingAppender() {
            super("auth-test", null, PatternLayout.createDefaultLayout(), false,
                    null);
        }

        @Override
        public void append(LogEvent event) {
            messages.add(event.getMessage().getFormattedMessage());
        }

        private List<String> messages() {
            return List.copyOf(messages);
        }
    }
}
