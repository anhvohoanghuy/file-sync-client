package com.example.file_sync_client.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "sync_roots")
@Getter
@Setter
public class SyncRoot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "absolute_path", nullable = false, unique = true)
    private String absolutePath;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_scanned_at", nullable = false)
    private Instant lastScannedAt;

    protected SyncRoot() {
    }

    public SyncRoot(String absolutePath, Instant now) {
        this.absolutePath = absolutePath;
        this.createdAt = now;
        this.lastScannedAt = now;
    }

}
