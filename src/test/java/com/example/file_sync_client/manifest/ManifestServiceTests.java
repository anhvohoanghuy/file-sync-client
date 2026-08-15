package com.example.file_sync_client.manifest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.file_sync_client.entity.SyncEntry;
import com.example.file_sync_client.entity.SyncEntryType;
import com.example.file_sync_client.entity.SyncRoot;
import com.example.file_sync_client.entity.SyncStatus;
import com.example.file_sync_client.repo.SyncEntryRepository;
import com.example.file_sync_client.repo.SyncRootRepository;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ManifestServiceTests {

    @TempDir
    private Path tempDirectory;

    private SyncEntryRepository entryRepository;
    private ManifestService manifestService;
    private SyncEntry entry;

    @BeforeEach
    void setUp() {
        SyncRootsProperties properties = new SyncRootsProperties();
        properties.setRoots(List.of(tempDirectory));
        SyncRootRepository rootRepository = mock(SyncRootRepository.class);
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
}
