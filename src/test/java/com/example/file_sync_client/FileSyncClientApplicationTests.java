package com.example.file_sync_client;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.CompleteUploadRequest;
import com.example.file_sync_client.file_service.dto.FileStatus;
import com.example.file_sync_client.file_service.dto.UploadCompletionResponse;
import com.example.file_sync_client.file_service.dto.UploadInitiationResponse;
import com.example.file_sync_client.file_service.dto.UploadPartResponse;
import com.example.file_sync_client.file_service.dto.UploadRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
class FileSyncClientApplicationTests {

    private static final HttpServer SERVER = startServer();
    private static final List<CapturedRequest> REQUESTS =
            new CopyOnWriteArrayList<>();

    @Autowired
    private FileServiceClient fileServiceClient;

    @MockitoBean
    private SyncApplicationRunner syncApplicationRunner;

    @DynamicPropertySource
    static void fileServiceProperties(DynamicPropertyRegistry registry) {
        registry.add("file-service.url", () -> "http://localhost:"
                + SERVER.getAddress().getPort());
    }

    @Test
    void contextLoads() {
        assertThat(fileServiceClient).isNotNull();
    }

    @Test
    void callsAllMultipartUploadEndpoints() {
        String authorization = "Bearer access-token";
        UploadInitiationResponse initiation = fileServiceClient.initiate(
                authorization,
                "device-1",
                new UploadRequest(
                        "documents/report.txt",
                        "report.txt",
                        3L,
                        "text/plain",
                        "sha256:abc"
                )
        );

        byte[] part = "abc".getBytes(StandardCharsets.UTF_8);
        UploadPartResponse uploadedPart = fileServiceClient.uploadPart(
                authorization,
                initiation.fileUploadId(),
                1,
                part
        );
        UploadCompletionResponse completion = fileServiceClient.complete(
                authorization,
                initiation.fileUploadId(),
                new CompleteUploadRequest(List.of(1), "sha256:abc")
        );
        var abortResponse = fileServiceClient.abort(
                authorization,
                initiation.fileUploadId()
        );
        var deleteResponse = fileServiceClient.delete(
                authorization,
                "device-1",
                "documents/report.txt"
        );

        assertThat(initiation.status()).isEqualTo(FileStatus.INITIATED);
        assertThat(uploadedPart.status()).isEqualTo(FileStatus.UPLOADING);
        assertThat(completion.status()).isEqualTo(FileStatus.COMPLETED);
        assertThat(abortResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(REQUESTS).hasSize(5);
        assertThat(REQUESTS).extracting(CapturedRequest::method)
                .containsExactly("POST", "PUT", "POST", "POST", "DELETE");
        assertThat(REQUESTS).extracting(CapturedRequest::path)
                .containsExactly(
                        "/files/uploads",
                        "/files/uploads/00000000-0000-0000-0000-000000000001/parts/1",
                        "/files/uploads/00000000-0000-0000-0000-000000000001/complete",
                        "/files/uploads/00000000-0000-0000-0000-000000000001/abort",
                        "/files"
                );
        assertThat(REQUESTS).allSatisfy(request -> assertThat(
                request.exchange().getRequestHeaders()
                        .getFirst(HttpHeaders.AUTHORIZATION)
        ).isEqualTo(authorization));
        assertThat(REQUESTS.get(0).exchange().getRequestHeaders()
                .getFirst("X-Device-Id")).isEqualTo("device-1");
        assertThat(REQUESTS.get(1).exchange().getRequestHeaders()
                .getFirst(HttpHeaders.CONTENT_LENGTH)).isEqualTo("3");
        assertThat(REQUESTS.get(1).body()).isEqualTo(part);
        assertThat(REQUESTS.get(4).exchange().getRequestURI().getQuery())
                .isEqualTo("relativePath=documents/report.txt");
        assertThat(new String(REQUESTS.get(2).body(), StandardCharsets.UTF_8))
                .contains("\"partNumbers\":[1]")
                .contains("\"expectedChecksum\":\"sha256:abc\"");
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("localhost", 0), 0);
            server.createContext(
                    "/files",
                    FileSyncClientApplicationTests::handle
            );
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Cannot start test HTTP server", exception);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readAllBytes();
        REQUESTS.add(new CapturedRequest(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                exchange,
                body
        ));

        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/abort") || "DELETE".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(HttpStatus.NO_CONTENT.value(), -1);
            exchange.close();
            return;
        }

        String response;
        if ("PUT".equals(exchange.getRequestMethod())) {
            response = """
                    {"fileUploadId":"00000000-0000-0000-0000-000000000001",\
                    "partNumber":1,"etag":"etag-1","status":"UPLOADING"}
                    """;
        } else if (path.endsWith("/complete")) {
            response = """
                    {"fileUploadId":"00000000-0000-0000-0000-000000000001",\
                    "objectKey":"user/report.txt","size":3,\
                    "checksum":"sha256:abc","status":"COMPLETED"}
                    """;
        } else {
            response = """
                    {"fileUploadId":"00000000-0000-0000-0000-000000000001",\
                    "objectKey":"user/report.txt","bucket":"file-sync",\
                    "status":"INITIATED","relativePath":"documents/report.txt",\
                    "warning":null}
                    """;
        }

        byte[] responseBody = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                HttpHeaders.CONTENT_TYPE, "application/json");
        exchange.sendResponseHeaders(HttpStatus.OK.value(), responseBody.length);
        exchange.getResponseBody().write(responseBody);
        exchange.close();
    }

    private record CapturedRequest(
            String method,
            String path,
            HttpExchange exchange,
            byte[] body
    ) {
    }
}
