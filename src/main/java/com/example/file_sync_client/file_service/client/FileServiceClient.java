package com.example.file_sync_client.file_service.client;

import com.example.file_sync_client.file_service.dto.CompleteUploadRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.AuthResponse;
import com.example.file_sync_client.file_service.dto.AuthContracts.LoginRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.RefreshTokenRequest;
import com.example.file_sync_client.file_service.dto.AuthContracts.UserProfileResponse;
import com.example.file_sync_client.file_service.dto.UploadCompletionResponse;
import com.example.file_sync_client.file_service.dto.UploadInitiationResponse;
import com.example.file_sync_client.file_service.dto.UploadPartResponse;
import com.example.file_sync_client.file_service.dto.UploadRequest;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(
        name = "file-service",
        url = "${file-service.url:http://localhost:8080}",
        configuration = FileServiceFeignConfiguration.class
)
public interface FileServiceClient {

    @PostMapping("/auth/login")
    AuthResponse login(@RequestBody LoginRequest request);

    @PostMapping("/auth/refresh")
    AuthResponse refresh(@RequestBody RefreshTokenRequest request);

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(@RequestBody RefreshTokenRequest request);

    @GetMapping("/users/me")
    UserProfileResponse currentUser(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization
    );

    @PostMapping("/files/uploads")
    UploadInitiationResponse initiate(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            @RequestHeader("X-Device-Id") String deviceId,
            @RequestBody UploadRequest request
    );

    @PutMapping(
            path = "/files/uploads/{fileUploadId}/parts/{partNumber}",
            consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE
    )
    UploadPartResponse uploadPart(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            @PathVariable("fileUploadId") UUID fileUploadId,
            @PathVariable("partNumber") int partNumber,
            @RequestBody byte[] data
    );

    @PostMapping("/files/uploads/{fileUploadId}/complete")
    UploadCompletionResponse complete(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            @PathVariable("fileUploadId") UUID fileUploadId,
            @RequestBody CompleteUploadRequest request
    );

    @PostMapping("/files/uploads/{fileUploadId}/abort")
    ResponseEntity<Void> abort(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            @PathVariable("fileUploadId") UUID fileUploadId
    );

    @DeleteMapping("/files")
    ResponseEntity<Void> delete(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            @RequestHeader("X-Device-Id") String deviceId,
            @RequestParam("relativePath") String relativePath
    );
}
