package com.example.file_sync_client.file_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.file_sync_client.manifest.SyncRootsProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RootConfinedSnapshotServiceTests {

    @TempDir
    private Path tempDirectory;

    @Test
    void parentSwapBetweenPinAndValidationNeverUploadsExternalBytes()
            throws IOException {
        Path root = Files.createDirectories(tempDirectory.resolve("root"));
        Path parent = Files.createDirectories(root.resolve("inside"));
        Path source = Files.writeString(parent.resolve("queued.txt"), "inside");
        Path parkedParent = root.resolve("parked-inside");
        Path outside = Files.createDirectories(tempDirectory.resolve("outside"));
        Files.writeString(outside.resolve("queued.txt"), "external-secret");
        RootConfinedSnapshotService.CaptureHooks hooks =
                new RootConfinedSnapshotService.CaptureHooks() {
                    @Override
                    public void beforePin(Path ignored) throws IOException {
                        Files.move(parent, parkedParent);
                        createDirectoryLink(parent, outside);
                    }

                    @Override
                    public void afterPin(Path ignored, Path pin) throws IOException {
                        Files.delete(parent);
                        Files.move(parkedParent, parent);
                    }
                };
        RootConfinedSnapshotService service = service(root, hooks);

        assertThatThrownBy(() -> service.capture(source))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("safe snapshot");
    }

    @Test
    void sameSizeMutationWithRestoredTimestampNeverProducesSnapshot()
            throws IOException {
        Path root = Files.createDirectories(tempDirectory.resolve("root"));
        Path source = Files.writeString(root.resolve("changing.txt"), "AAAA");
        FileTime originalTime = Files.getLastModifiedTime(source);
        AtomicInteger mutations = new AtomicInteger();
        RootConfinedSnapshotService.CaptureHooks hooks =
                new RootConfinedSnapshotService.CaptureHooks() {
                    @Override
                    public void afterFirstRead(Path ignored, Path pin)
                            throws IOException {
                        String next = mutations.getAndIncrement() % 2 == 0
                                ? "BBBB" : "AAAA";
                        Files.writeString(pin, next);
                        Files.setLastModifiedTime(pin, originalTime);
                    }
                };

        assertThatThrownBy(() -> service(root, hooks).capture(source))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("stable snapshot");
        assertThat(mutations).hasValue(RootConfinedSnapshotService.MAX_CAPTURE_ATTEMPTS);
    }

    @Test
    void stableSourceProducesImmutableSnapshotAndCleansPin() throws IOException {
        Path root = Files.createDirectories(tempDirectory.resolve("root"));
        byte[] payload = "stable-payload".getBytes(StandardCharsets.UTF_8);
        Path source = Files.write(root.resolve("stable.txt"), payload);
        AtomicInteger cleanups = new AtomicInteger();
        RootConfinedSnapshotService.CaptureHooks hooks =
                new RootConfinedSnapshotService.CaptureHooks() {
                    @Override
                    public void afterCleanup(Path stagingDirectory) {
                        assertThat(stagingDirectory).doesNotExist();
                        cleanups.incrementAndGet();
                    }
                };

        RootConfinedSnapshotService.ImmutableUploadSnapshot snapshot =
                service(root, hooks).capture(source);

        assertThat(snapshot.fileName()).isEqualTo("stable.txt");
        assertThat(snapshot.relativeDirectory()).isEmpty();
        assertThat(snapshot.size()).isEqualTo(payload.length);
        assertThat(snapshot.checksum()).isEqualTo(checksum(payload));
        assertThat(snapshot.parts()).containsExactly(payload);
        snapshot.parts().get(0)[0] = 0;
        assertThat(snapshot.parts()).containsExactly(payload);
        assertThat(cleanups).hasValue(1);
    }

    private RootConfinedSnapshotService service(
            Path root,
            RootConfinedSnapshotService.CaptureHooks hooks
    ) {
        SyncRootsProperties properties = new SyncRootsProperties();
        properties.setRoots(List.of(root));
        return new RootConfinedSnapshotService(properties, hooks);
    }

    private String checksum(byte[] bytes) {
        try {
            return "sha256:" + HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void createDirectoryLink(Path link, Path target) throws IOException {
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            Process process = new ProcessBuilder(
                    "cmd", "/c", "mklink", "/J",
                    link.toString(), target.toString()).redirectErrorStream(true).start();
            try {
                if (process.waitFor() != 0) {
                    throw new IOException("Cannot create junction: "
                            + new String(process.getInputStream().readAllBytes(),
                            StandardCharsets.UTF_8));
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while creating junction", exception);
            }
            return;
        }
        Files.createSymbolicLink(link, target);
    }
}
