package com.example.file_sync_client.manifest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.file_sync_client.entity.SyncEntry;
import com.example.file_sync_client.Dto.FileChangeType;
import com.example.file_sync_client.entity.SyncEntryType;
import com.example.file_sync_client.entity.SyncRoot;
import com.example.file_sync_client.entity.SyncStatus;
import com.example.file_sync_client.file_service.dto.FileStatus;
import com.example.file_sync_client.file_service.dto.UploadCompletionResponse;
import com.example.file_sync_client.file_service.dto.UploadInitiationResponse;
import com.example.file_sync_client.repo.SyncEntryRepository;
import com.example.file_sync_client.repo.SyncRootRepository;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ManifestServiceTests {

    @TempDir
    private Path tempDirectory;

    private SyncEntryRepository entryRepository;
    private SyncRootRepository rootRepository;
    private ManifestService manifestService;
    private SyncEntry entry;

    @BeforeEach
    void setUp() {
        SyncRootsProperties properties = new SyncRootsProperties();
        properties.setRoots(List.of(tempDirectory));
        rootRepository = mock(SyncRootRepository.class);
        entryRepository = mock(SyncEntryRepository.class);
        SyncRoot root = new SyncRoot(tempDirectory.toString(), Instant.EPOCH);
        root.setId(7L);
        entry = new SyncEntry(
                root,
                "documents/file.txt",
                "file.txt",
                SyncEntryType.FILE,
                0L,
                Instant.EPOCH,
                Instant.EPOCH
        );
        when(rootRepository.findAll()).thenReturn(List.of(root));
        when(entryRepository.findByRootIdAndRelativePath(
                7L, "documents/file.txt")).thenReturn(Optional.of(entry));
        manifestService = new ManifestService(
                properties, rootRepository, entryRepository);
    }

    @Test
    void ignoresPreviouslyConfiguredNestedRootAfterRemoval() {
        SyncRoot stale = new SyncRoot(tempDirectory.resolve("documents").toString(), Instant.EPOCH);
        stale.setId(8L);
        when(rootRepository.findAll()).thenReturn(List.of(entry.getRoot(), stale));
        manifestService.markUnsupported(tempDirectory.resolve("documents/file.txt"), "unsupported");
        assertThat(entry.getSyncStatus()).isEqualTo(SyncStatus.UNSUPPORTED);
        verify(entryRepository).save(entry);
    }

    @Test
    void marksExistingEntryUnsupportedByConfiguredRootAndPath() {
        Path path = tempDirectory.resolve("documents/file.txt");

        manifestService.markUnsupported(path, "zero-byte");

        assertThat(entry.getSyncStatus()).isEqualTo(SyncStatus.UNSUPPORTED);
        verify(entryRepository).save(entry);
    }

    @Test
    void marksExistingEntryUnknownByConfiguredRootAndPath() {
        Path path = tempDirectory.resolve("documents/file.txt");

        manifestService.markUnknown(path, "lost response");

        assertThat(entry.getSyncStatus()).isEqualTo(SyncStatus.UNKNOWN);
        verify(entryRepository).save(entry);
    }

    @Test
    void recordsInitiationAndCompletionMetadataOnMatchingEntry() {
        Path path = tempDirectory.resolve("documents/file.txt");
        UUID uploadId = UUID.randomUUID();
        UploadInitiationResponse initiation = new UploadInitiationResponse(
                uploadId, "objects/server-name", "files",
                FileStatus.INITIATED, "server/documents/file.txt",
                "server adjusted the path");

        manifestService.markUploadInitiated(path, initiation);

        assertThat(entry.getFileUploadId()).isEqualTo(uploadId);
        assertThat(entry.getRemoteObjectKey()).isEqualTo("objects/server-name");
        assertThat(entry.getRemoteRelativePath())
                .isEqualTo("server/documents/file.txt");
        assertThat(entry.getRemoteStatus()).isEqualTo("INITIATED");
        assertThat(entry.getRemoteWarning())
                .isEqualTo("server adjusted the path");

        manifestService.markUploadCompleted(path, new UploadCompletionResponse(
                uploadId, "objects/completed-name", 17L,
                "sha256:server-checksum", FileStatus.COMPLETED));

        assertThat(entry.getRemoteObjectKey())
                .isEqualTo("objects/completed-name");
        assertThat(entry.getContentHash()).isEqualTo("sha256:server-checksum");
        assertThat(entry.getRemoteStatus()).isEqualTo("COMPLETED");
        assertThat(entry.getRemoteRelativePath())
                .isEqualTo("server/documents/file.txt");
        assertThat(entry.getRemoteWarning())
                .isEqualTo("server adjusted the path");
        assertThat(entry.getSyncStatus()).isEqualTo(SyncStatus.SYNCED);
        assertThat(entry.getLastSyncedAt()).isNotNull();
        verify(entryRepository, times(2)).save(entry);
    }

    @Test
    void failureRetainsInitiationDiagnostics() {
        Path path = tempDirectory.resolve("documents/file.txt");
        UUID uploadId = UUID.randomUUID();
        manifestService.markUploadInitiated(path, new UploadInitiationResponse(
                uploadId, "objects/attempt", "files", FileStatus.INITIATED,
                "remote/file.txt", "provider warning"));

        manifestService.markUploadFailed(path, Instant.parse(
                "2026-08-15T06:00:00Z"));

        assertThat(entry.getSyncStatus()).isEqualTo(SyncStatus.FAILED);
        assertThat(entry.getFileUploadId()).isEqualTo(uploadId);
        assertThat(entry.getRemoteObjectKey()).isEqualTo("objects/attempt");
        assertThat(entry.getRemoteRelativePath()).isEqualTo("remote/file.txt");
        assertThat(entry.getRemoteWarning()).isEqualTo("provider warning");
    }

    @Test
    void pathOutsideConfiguredRootsCannotMutateManifest() {
        Path outside = tempDirectory.resolveSibling("outside/file.txt");

        assertThatThrownBy(() -> manifestService.markUploadInitiated(
                outside, new UploadInitiationResponse(
                        UUID.randomUUID(), "object", "files",
                        FileStatus.INITIATED, "file.txt", null)))
                .isInstanceOf(IllegalStateException.class);
        verify(entryRepository, never()).save(any());
    }

    @Test
    void repeatedDeleteEventsRetainPendingDeleteState() throws Exception {
        Path path = tempDirectory.resolve("documents/file.txt");

        manifestService.handleFilesystemEvent(FileChangeType.DELETE, path);
        manifestService.handleFilesystemEvent(FileChangeType.DELETE, path);

        assertThat(entry.getSyncStatus()).isEqualTo(SyncStatus.PENDING_DELETE);
        verify(entryRepository, times(2)).save(entry);
    }

    @Test
    void fileToDirectoryTransitionClearsRemoteMetadata() throws Exception {
        Path path = tempDirectory.resolve("documents/file.txt");
        UUID uploadId = UUID.randomUUID();
        manifestService.markUploadInitiated(path, new UploadInitiationResponse(
                uploadId, "objects/upload", "files", FileStatus.INITIATED,
                "remote/file.txt", "provider warning"));
        manifestService.markUploadCompleted(path, new UploadCompletionResponse(
                uploadId, "objects/completed", 17L,
                "sha256:server-checksum", FileStatus.COMPLETED));
        java.nio.file.Files.createDirectories(path);

        manifestService.handleFilesystemEvent(FileChangeType.MODIFY, path);

        assertThat(entry.getEntryType()).isEqualTo(SyncEntryType.DIRECTORY);
        assertThat(entry.getSizeBytes()).isNull();
        assertThat(entry.getContentHash()).isNull();
        assertThat(entry.getLastSyncedAt()).isNull();
        assertThat(entry.getFileUploadId()).isNull();
        assertThat(entry.getRemoteObjectKey()).isNull();
        assertThat(entry.getRemoteRelativePath()).isNull();
        assertThat(entry.getRemoteStatus()).isNull();
        assertThat(entry.getRemoteWarning()).isNull();
        assertThat(entry.getSyncStatus()).isEqualTo(SyncStatus.SYNCED);
    }
}

