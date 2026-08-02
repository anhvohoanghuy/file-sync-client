package com.example.file_sync_client.file_service;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.Dto.FileChangeType;
import com.example.file_sync_client.manifest.ManifestService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Component
public class FileWatcherService implements Runnable, AutoCloseable {
    private static final Logger LOGGER =
            LogManager.getLogger(FileWatcherService.class);

    private final WatchService watchService;
    private final ManifestService manifestService;
    private final FileSyncWorker worker;
    private final Map<WatchKey, Path> watchKeys = new ConcurrentHashMap<>();
    private final Map<Path, ScheduledFuture<?>> modifyTasks = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor();

    public FileWatcherService(
            WatchService watchService,
            ManifestService manifestService,
            FileSyncWorker worker
    ) {
        this.watchService = watchService;
        this.manifestService = manifestService;
        this.worker = worker;
    }

    public void registerRecursively(Path root) throws IOException {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedRoot)) {
            throw new IllegalArgumentException(
                    "Sync root is not a directory: " + normalizedRoot);
        }
        registerAllDirectories(normalizedRoot);
    }

    private void registerDirectory(Path directory) {
        try {
            WatchKey key = directory.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.ENTRY_DELETE
            );
            watchKeys.put(key, directory);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void registerAllDirectories(Path root) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(Files::isDirectory).forEach(this::registerDirectory);
        }
    }

    private void registerNewDirectoryRecursively(Path directory) {
        try {
            registerAllDirectories(directory);
        } catch (IOException | UncheckedIOException exception) {
            LOGGER.error("Cannot register watcher for {}", directory, exception);
        }
    }

    @Override
    public void run() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                processKey(watchService.take());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                LOGGER.info("File watcher was interrupted and will stop");
                break;
            } catch (ClosedWatchServiceException exception) {
                LOGGER.debug("Watch service was closed");
                break;
            } catch (RuntimeException exception) {
                LOGGER.error("Unexpected error while processing file events",
                        exception);
            }
        }
    }

    private void processKey(WatchKey key) {
        Path watchedDirectory = watchKeys.get(key);
        if (watchedDirectory == null) {
            key.reset();
            return;
        }

        for (WatchEvent<?> event : key.pollEvents()) {
            processEvent(watchedDirectory, event);
        }

        if (!key.reset()) {
            watchKeys.remove(key);
        }
    }

    private void processEvent(Path watchedDirectory, WatchEvent<?> event) {
        WatchEvent.Kind<?> kind = event.kind();
        if (kind == StandardWatchEventKinds.OVERFLOW) {
            dispatch(FileChangeType.RESCAN_DIRECTORY, watchedDirectory);
            return;
        }

        Path fullPath = watchedDirectory.resolve((Path) event.context())
                .toAbsolutePath().normalize();
        if (kind == StandardWatchEventKinds.ENTRY_CREATE) {
            if (Files.isDirectory(fullPath)) {
                registerNewDirectoryRecursively(fullPath);
            }
            dispatch(FileChangeType.CREATE, fullPath);
        } else if (kind == StandardWatchEventKinds.ENTRY_MODIFY) {
            debounceModify(fullPath);
        } else if (kind == StandardWatchEventKinds.ENTRY_DELETE) {
            dispatch(FileChangeType.DELETE, fullPath);
        }
    }

    private void debounceModify(Path path) {
        modifyTasks.compute(path, (key, oldTask) -> {
            if (oldTask != null) {
                oldTask.cancel(false);
            }
            return scheduler.schedule(() -> {
                try {
                    dispatch(FileChangeType.MODIFY, path);
                } finally {
                    modifyTasks.remove(key);
                }
            }, 2, TimeUnit.SECONDS);
        });
    }

    private void dispatch(FileChangeType type, Path path) {
        if (type == FileChangeType.RESCAN_DIRECTORY) {
            worker.enqueue(new FileChangeMessage(type, path));
        }
        try {
            manifestService.handleFilesystemEvent(type, path)
                    .forEach(worker::enqueue);
        } catch (IOException | RuntimeException exception) {
            LOGGER.error("Cannot update manifest for {} event at {}", type,
                    path, exception);
        }
    }

    @Override
    public void close() throws IOException {
        scheduler.shutdownNow();
        watchService.close();
    }
}
