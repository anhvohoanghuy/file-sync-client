package com.example.file_sync_client.manifest;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "sync")
public class SyncRootsProperties {
    private List<Path> roots = new ArrayList<>();

    public List<Path> getRoots() {
        return roots;
    }

    public void setRoots(List<Path> roots) {
        this.roots = roots == null ? new ArrayList<>() : new ArrayList<>(roots);
    }
}
