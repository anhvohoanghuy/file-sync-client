package com.example.file_sync_client.file_service;
import com.example.file_sync_client.file_service.dto.AuthContracts.AuthResponse;
import java.util.concurrent.atomic.AtomicReference;
/** Process-local startup credential, consumed once and never put in config/logs. */
public final class GoogleSessionSeed {
 private final AtomicReference<AuthResponse> value;
 public GoogleSessionSeed(AuthResponse response){value=new AtomicReference<>(response);}
 public AuthResponse take(){var response=value.getAndSet(null);if(response==null)throw new IllegalStateException("Google session expired. Restart sync and sign in again.");return response;}
}