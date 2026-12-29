package com.example.file_sync_client.config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;
class AuthDeviceIdTest {
 @TempDir Path tmp;
 @Test void fallbackIsPersistedAndExplicitLabelIsPreserved() {
  Path file=tmp.resolve("auth-device-id");
  String first=AuthDeviceId.resolve("local-device",file);
  assertThat(first).matches("[0-9a-f-]{36}");
  assertThat(AuthDeviceId.resolve("local-device",file)).isEqualTo(first);
  assertThat(AuthDeviceId.resolve("desktop-a",file)).isEqualTo("desktop-a");
 }
}
