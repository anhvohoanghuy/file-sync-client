package com.example.file_sync_client.repo;

import com.example.file_sync_client.entity.SyncEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import com.example.file_sync_client.entity.SyncStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface SyncEntryRepository extends JpaRepository<SyncEntry, Long> {
    interface StatusCount {
        SyncStatus getStatus();
        long getTotal();
    }
    @Query("select e.syncStatus as status, count(e) as total from SyncEntry e where e.root.absolutePath in :roots and e.entryType = com.example.file_sync_client.entity.SyncEntryType.FILE group by e.syncStatus")
    List<StatusCount> countFilesByStatus(@Param("roots") List<String> roots);

    @Query("select e from SyncEntry e join fetch e.root where e.root.absolutePath in :roots and e.entryType = com.example.file_sync_client.entity.SyncEntryType.FILE order by e.updatedAt desc, e.id desc")
    List<SyncEntry> recentFiles(@Param("roots") List<String> roots, Pageable page);

    List<SyncEntry> findAllByRootId(Long rootId);

    Optional<SyncEntry> findByRootIdAndRelativePath(Long rootId, String relativePath);
}

