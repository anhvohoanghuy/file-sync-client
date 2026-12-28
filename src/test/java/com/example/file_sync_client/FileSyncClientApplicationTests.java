package com.example.file_sync_client;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.file_sync_client.file_service.client.FileServiceClient;
import org.junit.jupiter.api.Test;
import com.example.file_sync_client.entity.*;
import com.example.file_sync_client.repo.SyncEntryRepository;
import com.example.file_sync_client.repo.SyncRootRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
class FileSyncClientApplicationTests {

    @Autowired
    private FileServiceClient fileServiceClient;

    @Autowired
    private SyncEntryRepository entries;
    @Autowired
    private SyncRootRepository roots;
    @MockitoBean
    private SyncApplicationRunner syncApplicationRunner;

    @Test
    @Transactional
    void dashboardReturnsOnlyFilesFromSelectedRoots() {
        Instant now = Instant.now();
        SyncRoot selected = roots.save(new SyncRoot("selected-" + UUID.randomUUID(), now));
        SyncRoot other = roots.save(new SyncRoot("other-" + UUID.randomUUID(), now));
        SyncEntry pending = new SyncEntry(selected, "a.txt", "a.txt", SyncEntryType.FILE, 1L, now, now);
        SyncEntry synced = new SyncEntry(selected, "b.txt", "b.txt", SyncEntryType.FILE, 1L, now, now);
        synced.markSynced("checksum", now.plusSeconds(1));
        SyncEntry directory = new SyncEntry(selected, "directory", "directory", SyncEntryType.DIRECTORY, null, now, now);
        SyncEntry unselectedFile = new SyncEntry(other, "other.txt", "other.txt", SyncEntryType.FILE, 1L, now, now);
        entries.saveAllAndFlush(List.of(pending, synced, directory, unselectedFile));
        List<String> scope = List.of(selected.getAbsolutePath());
        assertThat(entries.countFilesByStatus(scope))
                .extracting(SyncEntryRepository.StatusCount::getStatus)
                .containsExactlyInAnyOrder(SyncStatus.PENDING, SyncStatus.SYNCED);
        assertThat(entries.countFilesByStatus(scope))
                .extracting(SyncEntryRepository.StatusCount::getTotal)
                .containsExactly(1L, 1L);
        assertThat(entries.recentFiles(scope, PageRequest.of(0, 1)))
                .extracting(SyncEntry::getRelativePath).containsExactly("b.txt");
    }

    @Test
    void contextLoadsWithFileServiceClientWired() {
        assertThat(fileServiceClient).isNotNull();
    }
}

