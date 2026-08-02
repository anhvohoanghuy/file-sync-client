package com.example.file_sync_client.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "sync_entries", uniqueConstraints =
        @UniqueConstraint(columnNames = {"root_id", "relative_path"}))
@Getter
@Setter
public class SyncEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "root_id", nullable = false)
    private SyncRoot root;

    @Column(name = "relative_path", nullable = false)
    private String relativePath;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false)
    private SyncEntryType entryType;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Column(name = "modified_at", nullable = false)
    private Instant modifiedAt;

    @Column(name = "content_hash")
    private String contentHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "sync_status", nullable = false)
    private SyncStatus syncStatus;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SyncEntry() {
    }

    public SyncEntry(SyncRoot root, String relativePath, String name,
                     SyncEntryType entryType, Long sizeBytes,
                     Instant modifiedAt, Instant now) {
        this.root = root;
        this.relativePath = relativePath;
        this.name = name;
        this.entryType = entryType;
        this.sizeBytes = sizeBytes;
        this.modifiedAt = modifiedAt;
        this.syncStatus = entryType == SyncEntryType.FILE
                ? SyncStatus.PENDING : SyncStatus.SYNCED;
        this.createdAt = now;
        this.updatedAt = now;
    }


    public void refresh(String name, SyncEntryType entryType, Long sizeBytes,
                        Instant modifiedAt, Instant now) {
        this.name = name;
        this.entryType = entryType;
        this.sizeBytes = sizeBytes;
        this.modifiedAt = modifiedAt;
        this.updatedAt = now;
        if (entryType == SyncEntryType.FILE) {
            this.contentHash = null;
            this.lastSyncedAt = null;
            this.syncStatus = SyncStatus.PENDING;
        } else {
            this.syncStatus = SyncStatus.SYNCED;
        }
    }

    public void markPendingDelete(Instant now) {
        this.contentHash = null;
        this.lastSyncedAt = null;
        this.syncStatus = SyncStatus.PENDING_DELETE;
        this.updatedAt = now;
    }

    public void markSynced(String contentHash, Instant syncedAt) {
        this.contentHash = contentHash;
        this.lastSyncedAt = syncedAt;
        this.syncStatus = SyncStatus.SYNCED;
        this.updatedAt = syncedAt;
    }

    public void markFailed(Instant now) {
        this.syncStatus = SyncStatus.FAILED;
        this.updatedAt = now;
    }
}
