package com.example.file_sync_client;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.file_service.AuthenticationService;
import com.example.file_sync_client.file_service.FileSyncWorker;
import com.example.file_sync_client.file_service.FileWatcherService;
import com.example.file_sync_client.manifest.SyncRootsProperties;
import com.example.file_sync_client.manifest.ManifestService;
import jakarta.annotation.PreDestroy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
public class SyncApplicationRunner implements ApplicationRunner {
    private static final Logger LOGGER =
            LogManager.getLogger(SyncApplicationRunner.class);

    private final AuthenticationService authenticationService;
    private final ManifestService manifestService;
    private final SyncRootsProperties syncRootsProperties;
    private final FileWatcherService watcher;
    private final FileSyncWorker worker;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    public SyncApplicationRunner(
            AuthenticationService authenticationService,
            ManifestService manifestService,
            SyncRootsProperties syncRootsProperties,
            FileWatcherService watcher,
            FileSyncWorker worker
    ) {
        this.authenticationService = authenticationService;
        this.manifestService = manifestService;
        this.syncRootsProperties = syncRootsProperties;
        this.watcher = watcher;
        this.worker = worker;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        authenticationService.startSession();

        List<FileChangeMessage> initialMessages =
                manifestService.reconcileConfiguredRoots();

        for (Path root : syncRootsProperties.getRoots()) {
            watcher.registerRecursively(root);
        }

        executor.execute(worker);
        executor.execute(watcher);
        initialMessages.forEach(worker::enqueue);
        LOGGER.info("File sync started with {} configured root(s) and {} initial event(s)",
                syncRootsProperties.getRoots().size(), initialMessages.size());
    }

    @PreDestroy
    public void stop() {
        LOGGER.info("Stopping file sync background tasks");
        executor.shutdownNow();
    }
}
