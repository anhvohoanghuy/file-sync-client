package com.example.file_sync_client.file_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.file_sync_client.SyncApplicationRunner;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.CompleteUploadRequest;
import com.example.file_sync_client.file_service.dto.UploadRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.DeleteMapping;

@SpringBootTest
class UploadLifecycleContractTests {

    private static final UUID UPLOAD_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000123");
    private static final List<CapturedRequest> REQUESTS =
            new CopyOnWriteArrayList<>();
    private static final HttpServer SERVER = startServer();

    @Autowired
    private FileServiceClient client;

    @MockitoBean
    private SyncApplicationRunner syncApplicationRunner;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("file-service.url", () -> "http://localhost:"
                + SERVER.getAddress().getPort());
    }

    @BeforeEach
    void clearRequests() {
        REQUESTS.clear();
    }

    @Test
    void sendsExactInitiatePartCompleteAndAbortContracts() {
        String authorization = "Bearer current-access";
        client.initiate(
                authorization,
                "device-7",
                new UploadRequest(
                        "documents", "hello.txt", 5L, "text/plain",
                        "sha256:abc"));
        client.uploadPart(
                authorization, UPLOAD_ID, 1,
                "hello".getBytes(StandardCharsets.UTF_8));
        client.complete(
                authorization, UPLOAD_ID,
                new CompleteUploadRequest(List.of(1), "sha256:abc"));
        client.abort(authorization, UPLOAD_ID);

        assertThat(REQUESTS).extracting(CapturedRequest::method)
                .containsExactly("POST", "PUT", "POST", "POST");
        assertThat(REQUESTS).extracting(CapturedRequest::path)
                .containsExactly(
                        "/files/uploads",
                        "/files/uploads/" + UPLOAD_ID + "/parts/1",
                        "/files/uploads/" + UPLOAD_ID + "/complete",
                        "/files/uploads/" + UPLOAD_ID + "/abort");
        assertThat(REQUESTS).allSatisfy(request ->
                assertThat(request.authorization()).isEqualTo(authorization));
        assertThat(REQUESTS.get(0).deviceId()).isEqualTo("device-7");
        assertThat(REQUESTS.subList(1, 4)).allSatisfy(request ->
                assertThat(request.deviceId()).isNull());
        assertThat(body(REQUESTS.get(0))).isEqualTo(
                "{\"path\":\"documents\",\"fileName\":\"hello.txt\","
                        + "\"size\":5,\"contentType\":\"text/plain\","
                        + "\"checksum\":\"sha256:abc\"}");
        assertThat(REQUESTS.get(1).contentType())
                .startsWith(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        assertThat(REQUESTS.get(1).contentLength()).isEqualTo("5");
        assertThat(body(REQUESTS.get(1))).isEqualTo("hello");
        assertThat(body(REQUESTS.get(2))).isEqualTo(
                "{\"partNumbers\":[1],\"expectedChecksum\":\"sha256:abc\"}");
        assertThat(REQUESTS.get(3).body()).isEmpty();
        assertThat(REQUESTS).noneMatch(request ->
                "DELETE".equals(request.method()));
    }

    @Test
    void clientContractContainsNoDeleteMapping() {
        assertThat(List.of(FileServiceClient.class.getMethods()))
                .noneMatch(method -> method.isAnnotationPresent(
                        DeleteMapping.class));
    }

    @Test
    void clientExposesOnlyApprovedHeadlessAgentOperations() {
        assertThat(FileServiceClient.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder(
                        "login",
                        "refresh",
                        "logout",
                        "currentUser",
                        "initiate",
                        "uploadPart",
                        "complete",
                        "abort"
                );
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("localhost", 0), 0);
            server.createContext("/files/uploads",
                    UploadLifecycleContractTests::handle);
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Cannot start upload contract server", exception);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        byte[] requestBody = exchange.getRequestBody().readAllBytes();
        REQUESTS.add(new CapturedRequest(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION),
                exchange.getRequestHeaders().getFirst("X-Device-Id"),
                exchange.getRequestHeaders().getFirst(HttpHeaders.CONTENT_TYPE),
                exchange.getRequestHeaders().getFirst(HttpHeaders.CONTENT_LENGTH),
                requestBody));

        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/abort")) {
            exchange.sendResponseHeaders(HttpStatus.NO_CONTENT.value(), -1);
            exchange.close();
            return;
        }
        String response;
        if (path.endsWith("/parts/1")) {
            response = "{\"fileUploadId\":\"" + UPLOAD_ID
                    + "\",\"partNumber\":1,\"etag\":\"etag\","
                    + "\"status\":\"UPLOADING\"}";
        } else if (path.endsWith("/complete")) {
            response = "{\"fileUploadId\":\"" + UPLOAD_ID
                    + "\",\"objectKey\":\"object\",\"size\":5,"
                    + "\"checksum\":\"sha256:abc\","
                    + "\"status\":\"COMPLETED\"}";
        } else {
            response = "{\"fileUploadId\":\"" + UPLOAD_ID
                    + "\",\"objectKey\":\"object\",\"bucket\":\"files\","
                    + "\"status\":\"INITIATED\","
                    + "\"relativePath\":\"documents/hello.txt\","
                    + "\"warning\":null}";
        }
        byte[] responseBody = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
        exchange.sendResponseHeaders(HttpStatus.OK.value(), responseBody.length);
        exchange.getResponseBody().write(responseBody);
        exchange.close();
    }

    private static String body(CapturedRequest request) {
        return new String(request.body(), StandardCharsets.UTF_8);
    }

    private record CapturedRequest(
            String method,
            String path,
            String authorization,
            String deviceId,
            String contentType,
            String contentLength,
            byte[] body
    ) {
    }
}
