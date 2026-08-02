package com.example.file_sync_client;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.file_service.FileSyncWorker;
import com.example.file_sync_client.file_service.FileWatcherService;
import com.example.file_sync_client.manifest.SyncRootsProperties;
import com.example.file_sync_client.manifest.ManifestService;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
public class SyncApplicationRunner implements ApplicationRunner {

    private final ManifestService manifestService;
    private final SyncRootsProperties syncRootsProperties;
    private final FileWatcherService watcher;
    private final FileSyncWorker worker;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    public SyncApplicationRunner(
            ManifestService manifestService,
            SyncRootsProperties syncRootsProperties,
            FileWatcherService watcher,
            FileSyncWorker worker
    ) {
        this.manifestService = manifestService;
        this.syncRootsProperties = syncRootsProperties;
        this.watcher = watcher;
        this.worker = worker;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        List<FileChangeMessage> initialMessages =
                manifestService.reconcileConfiguredRoots();

        for (Path root : syncRootsProperties.getRoots()) {
            watcher.registerRecursively(root);
        }

        executor.submit(worker);
        executor.submit(watcher);
        initialMessages.forEach(worker::enqueue);
    }

    @PreDestroy
    public void stop() {
        executor.shutdownNow();
    }
}
