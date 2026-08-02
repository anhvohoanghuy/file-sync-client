package com.example.file_sync_client.repo;

import com.example.file_sync_client.entity.SyncEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SyncEntryRepository extends JpaRepository<SyncEntry, Long> {
    List<SyncEntry> findAllByRootId(Long rootId);

    Optional<SyncEntry> findByRootIdAndRelativePath(Long rootId, String relativePath);
}
