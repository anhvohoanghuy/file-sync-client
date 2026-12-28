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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Component
public class SyncApplicationRunner implements ApplicationRunner {
    private static final Logger LOGGER =
            LogManager.getLogger(SyncApplicationRunner.class);
    static final Duration TRANSPORT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    static final Duration TRANSPORT_READ_TIMEOUT = Duration.ofSeconds(60);
    static final Duration CLEANUP_GRACE = Duration.ofSeconds(2);
    static final Duration SHUTDOWN_TIMEOUT = TRANSPORT_CONNECT_TIMEOUT
            .plus(TRANSPORT_READ_TIMEOUT)
            .plus(CLEANUP_GRACE);

    private final AuthenticationService authenticationService;
    private final ManifestService manifestService;
    private final SyncRootsProperties syncRootsProperties;
    private final FileWatcherService watcher;
    private final FileSyncWorker worker;
    private final ExecutorService executor;
    private final Duration shutdownTimeout;
    private volatile boolean workerRunning;
    private volatile boolean watcherRunning;

    public boolean isWorkerRunning() { return workerRunning; }
    public boolean isWatcherRunning() { return watcherRunning; }

    @Autowired
    public SyncApplicationRunner(
            AuthenticationService authenticationService,
            ManifestService manifestService,
            SyncRootsProperties syncRootsProperties,
            FileWatcherService watcher,
            FileSyncWorker worker
    ) {
        this(
                authenticationService,
                manifestService,
                syncRootsProperties,
                watcher,
                worker,
                Executors.newFixedThreadPool(2),
                SHUTDOWN_TIMEOUT
        );
    }

    SyncApplicationRunner(
            AuthenticationService authenticationService,
            ManifestService manifestService,
            SyncRootsProperties syncRootsProperties,
            FileWatcherService watcher,
            FileSyncWorker worker,
            ExecutorService executor,
            Duration shutdownTimeout
    ) {
        this.authenticationService = authenticationService;
        this.manifestService = manifestService;
        this.syncRootsProperties = syncRootsProperties;
        this.watcher = watcher;
        this.worker = worker;
        this.executor = Objects.requireNonNull(executor, "executor must not be null");
        this.shutdownTimeout = Objects.requireNonNull(
                shutdownTimeout,
                "shutdownTimeout must not be null"
        );
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        authenticationService.startSession();

        List<FileChangeMessage> initialMessages =
                manifestService.reconcileConfiguredRoots();

        for (Path root : syncRootsProperties.getRoots()) {
            watcher.registerRecursively(root);
        }

        executor.execute(() -> {
            workerRunning = true;
            try { worker.run(); }
            finally { workerRunning = false;if(authenticationService.isRevoked())executor.shutdownNow(); }
        });
        executor.execute(() -> {
            watcherRunning = true;
            try { watcher.run(); }
            finally { watcherRunning = false; }
        });
        initialMessages.forEach(worker::enqueue);
        LOGGER.info("File sync started with {} configured root(s) and {} initial event(s)",
                syncRootsProperties.getRoots().size(), initialMessages.size());
    }

    @PreDestroy
    public void stop() {
        LOGGER.info("Stopping file sync background tasks");
        worker.stopAccepting();
        executor.shutdownNow();
        try {
            executor.awaitTermination(
                    shutdownTimeout.toMillis(),
                    TimeUnit.MILLISECONDS
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOGGER.debug("Interrupted while waiting for file sync tasks to stop");
        } finally {
            authenticationService.logout();
        }
    }
}

