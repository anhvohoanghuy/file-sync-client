package com.example.file_sync_client.file_service.dto;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Wire contracts mirrored from file-sync-service authentication controllers. */
public final class AuthContracts {

    private AuthContracts() {
    }

    public record LoginRequest(String username, String password) {
        @Override
        public String toString() {
            return "LoginRequest[username=" + username + ", password=<redacted>]";
        }
    }

    public record RefreshTokenRequest(String refreshToken) {
        @Override
        public String toString() {
            return "RefreshTokenRequest[refreshToken=<redacted>]";
        }
    }

    public record AuthResponse(
            String accessToken,
            String refreshToken,
            String tokenType,
            long accessExpiresIn,
            long refreshExpiresIn
    ) {
        @Override
        public String toString() {
            return "AuthResponse[accessToken=<redacted>, refreshToken=<redacted>, "
                    + "tokenType=" + tokenType + ", accessExpiresIn="
                    + accessExpiresIn + ", refreshExpiresIn="
                    + refreshExpiresIn + "]";
        }
    }

    public record UserProfileResponse(
            UUID id,
            String name,
            String email,
            boolean emailVerified,
            Instant emailVerifiedAt,
            Set<String> roles
    ) {
    }
}
