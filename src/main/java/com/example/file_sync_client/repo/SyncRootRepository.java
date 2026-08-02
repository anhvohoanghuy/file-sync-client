package com.example.file_sync_client.repo;

import com.example.file_sync_client.entity.SyncRoot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SyncRootRepository extends JpaRepository<SyncRoot, Long> {
    Optional<SyncRoot> findByAbsolutePath(String absolutePath);
}
