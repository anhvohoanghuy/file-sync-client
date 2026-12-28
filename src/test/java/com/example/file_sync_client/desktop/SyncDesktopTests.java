package com.example.file_sync_client.desktop;

import org.junit.jupiter.api.Test;
import java.net.URI;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncDesktopTests {
    @Test
    void onlyAcceptsHttpsOrExplicitLoopbackDevelopment() {
        assertThat(SyncDesktop.validatedOrigin("HTTPS://Example.com:443/", false))
                .isEqualTo(URI.create("https://example.com:443"));
        assertThat(SyncDesktop.validatedOrigin("http://localhost:8080", true))
                .isEqualTo(URI.create("http://localhost:8080"));
        for (String bad : new String[]{"http://example.com", "https://user:pass@example.com",
                "https://example.com/path", "https://example.com?token=hidden", "file:///tmp"}) {
            assertThatThrownBy(() -> SyncDesktop.validatedOrigin(bad, true)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> SyncDesktop.validatedOrigin("http://localhost:8080", false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void manifestProfileSeparatesAccountsDevicesAndOrigins() {
        URI origin = URI.create("https://example.com");
        String a = SyncDesktop.profileKey(origin, "alice", "device1");
        assertThat(a).matches("[a-f0-9]{64}").isEqualTo(SyncDesktop.profileKey(origin, "alice", "device1"));
        assertThat(a).isNotEqualTo(SyncDesktop.profileKey(origin, "bob", "device1"));
        assertThat(a).isNotEqualTo(SyncDesktop.profileKey(origin, "alice", "device2"));
        assertThat(a).isNotEqualTo(SyncDesktop.profileKey(URI.create("https://other.example"), "alice", "device1"));
    }
}
