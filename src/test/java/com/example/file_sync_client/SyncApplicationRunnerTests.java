package com.example.file_sync_client;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.Dto.FileChangeType;
import com.example.file_sync_client.file_service.AuthenticationService;
import com.example.file_sync_client.file_service.FileSyncWorker;
import com.example.file_sync_client.file_service.FileWatcherService;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.FileStatus;
import com.example.file_sync_client.file_service.dto.UploadInitiationResponse;
import com.example.file_sync_client.file_service.error.RemoteCallExecutor;
import com.example.file_sync_client.manifest.ManifestService;
import com.example.file_sync_client.manifest.SyncRootsProperties;
import com.example.file_sync_client.config.FileServiceProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.boot.ApplicationArguments;
import org.springframework.http.ResponseEntity;

class SyncApplicationRunnerTests {

    @Test
    void shutdownTimeoutCoversTransportAndCleanupGrace() {
        assertThat(SyncApplicationRunner.SHUTDOWN_TIMEOUT)
                .isGreaterThanOrEqualTo(Duration.ofSeconds(67));
    }

    @TempDir
    private Path tempDirectory;

    @Test
    void startsOnlyAfterAuthenticatedIdentityIsValidated() throws Exception {
        AuthenticationService authenticationService =
                mock(AuthenticationService.class);
        ManifestService manifestService = mock(ManifestService.class);
        SyncRootsProperties roots = new SyncRootsProperties();
        Path root = Path.of("sync-root");
        roots.setRoots(List.of(root));
        FileWatcherService watcher = mock(FileWatcherService.class);
        FileSyncWorker worker = mock(FileSyncWorker.class);
        FileChangeMessage initialMessage = new FileChangeMessage(
                FileChangeType.CREATE,
                root.resolve("initial.txt")
        );
        when(manifestService.reconcileConfiguredRoots())
                .thenReturn(List.of(initialMessage));
        SyncApplicationRunner runner = new SyncApplicationRunner(
                authenticationService,
                manifestService,
                roots,
                watcher,
                worker
        );

        try {
            runner.run(mock(ApplicationArguments.class));

            InOrder startup = inOrder(
                    authenticationService,
                    manifestService,
                    watcher,
                    worker
            );
            startup.verify(authenticationService).startSession();
            startup.verify(manifestService).reconcileConfiguredRoots();
            startup.verify(watcher).registerRecursively(root);
            startup.verify(worker).enqueue(initialMessage);
        } finally {
            runner.stop();
        }
    }

    @Test
    void rejectedIdentityLeavesSynchronizationCollaboratorsUntouched() {
        AuthenticationService authenticationService =
                mock(AuthenticationService.class);
        ManifestService manifestService = mock(ManifestService.class);
        SyncRootsProperties roots = new SyncRootsProperties();
        roots.setRoots(List.of(Path.of("sync-root")));
        FileWatcherService watcher = mock(FileWatcherService.class);
        FileSyncWorker worker = mock(FileSyncWorker.class);
        when(authenticationService.startSession())
                .thenThrow(new IllegalStateException(
                        "Authenticated identity validation failed"));
        SyncApplicationRunner runner = new SyncApplicationRunner(
                authenticationService,
                manifestService,
                roots,
                watcher,
                worker
        );

        assertThatThrownBy(
                () -> runner.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Authenticated identity validation failed");

        verifyNoInteractions(manifestService, watcher, worker);
    }

    @Test
    void waitsForInFlightAbortBeforeLogout() throws Exception {
        Path file = tempDirectory.resolve("in-flight.txt");
        Files.writeString(file, "upload content");
        UUID uploadId = UUID.randomUUID();
        CountDownLatch partStarted = new CountDownLatch(1);
        CountDownLatch releasePart = new CountDownLatch(1);
        CountDownLatch abortCompleted = new CountDownLatch(1);
        FileServiceClient client = mock(FileServiceClient.class);
        AuthenticationService authenticationService =
                mock(AuthenticationService.class);
        when(authenticationService.authorizationContext())
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer active-token", 1));
        when(client.initiate(eq("Bearer active-token"), eq("device-1"), any()))
                .thenReturn(new UploadInitiationResponse(
                        uploadId,
                        "in-flight.txt",
                        "files",
                        FileStatus.INITIATED,
                        "in-flight.txt",
                        null
                ));
        when(client.uploadPart(eq("Bearer active-token"), eq(uploadId),
                eq(1), any())).thenAnswer(invocation -> {
                    partStarted.countDown();
                    try {
                        releasePart.await();
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("part interrupted");
                    }
                    throw new AssertionError("Upload part should be interrupted");
                });
        when(client.abort("Bearer active-token", uploadId))
                .thenAnswer(invocation -> {
                    abortCompleted.countDown();
                    return ResponseEntity.noContent().build();
                });
        SyncRootsProperties roots = new SyncRootsProperties();
        roots.setRoots(List.of(tempDirectory));
        ManifestService manifestService = mock(ManifestService.class);
        FileSyncWorker worker = new FileSyncWorker(
                new ArrayBlockingQueue<>(4),
                client,
                authenticationService,
                new RemoteCallExecutor(authenticationService),
                new FileServiceProperties("user", "password", "device-1"),
                roots,
                manifestService
        );
        when(manifestService.reconcileConfiguredRoots()).thenReturn(List.of(
                new FileChangeMessage(FileChangeType.CREATE, file)
        ));
        ExecutorService runnerExecutor = Executors.newFixedThreadPool(2);
        SyncApplicationRunner runner = new SyncApplicationRunner(
                authenticationService,
                manifestService,
                roots,
                mock(FileWatcherService.class),
                worker,
                runnerExecutor,
                Duration.ofSeconds(2)
        );

        try {
            runner.run(mock(ApplicationArguments.class));
            assertThat(partStarted.await(2, TimeUnit.SECONDS)).isTrue();

            runner.stop();

            assertThat(abortCompleted.getCount()).isZero();
            InOrder cleanup = inOrder(client, authenticationService);
            cleanup.verify(client).abort("Bearer active-token", uploadId);
            cleanup.verify(authenticationService).logout();
        } finally {
            releasePart.countDown();
            runnerExecutor.shutdownNow();
            worker.stopUploadExecutor();
        }
    }

    @Test
    void stopRejectsNewIntakeAndUsesBoundedWaitBeforeLogout()
            throws Exception {
        AuthenticationService authenticationService =
                mock(AuthenticationService.class);
        FileSyncWorker worker = mock(FileSyncWorker.class);
        ExecutorService executor = mock(ExecutorService.class);
        Duration timeout = Duration.ofMillis(25);
        when(executor.awaitTermination(timeout.toMillis(),
                TimeUnit.MILLISECONDS)).thenReturn(false);
        SyncApplicationRunner runner = runner(
                authenticationService, worker, executor, timeout);

        runner.stop();

        InOrder shutdown = inOrder(worker, executor, authenticationService);
        shutdown.verify(worker).stopAccepting();
        shutdown.verify(executor).shutdownNow();
        shutdown.verify(executor).awaitTermination(
                timeout.toMillis(), TimeUnit.MILLISECONDS);
        shutdown.verify(authenticationService).logout();
    }

    @Test
    void interruptedShutdownRestoresInterruptAndStillLogsOutLast()
            throws Exception {
        AuthenticationService authenticationService =
                mock(AuthenticationService.class);
        FileSyncWorker worker = mock(FileSyncWorker.class);
        ExecutorService executor = mock(ExecutorService.class);
        Duration timeout = Duration.ofMillis(25);
        when(executor.awaitTermination(timeout.toMillis(),
                TimeUnit.MILLISECONDS)).thenThrow(new InterruptedException());
        SyncApplicationRunner runner = runner(
                authenticationService, worker, executor, timeout);

        try {
            runner.stop();

            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            InOrder shutdown = inOrder(worker, executor, authenticationService);
            shutdown.verify(worker).stopAccepting();
            shutdown.verify(executor).shutdownNow();
            shutdown.verify(executor).awaitTermination(
                    timeout.toMillis(), TimeUnit.MILLISECONDS);
            shutdown.verify(authenticationService).logout();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void workerRejectsEnqueueAfterIntakeStops() {
        AuthenticationService authenticationService =
                mock(AuthenticationService.class);
        FileSyncWorker worker = new FileSyncWorker(
                new ArrayBlockingQueue<>(2),
                mock(FileServiceClient.class),
                authenticationService,
                new RemoteCallExecutor(authenticationService),
                new FileServiceProperties("user", "password", "device-1"),
                roots(tempDirectory),
                mock(ManifestService.class)
        );
        FileChangeMessage first = new FileChangeMessage(
                FileChangeType.CREATE, tempDirectory.resolve("first.txt"));
        FileChangeMessage rejected = new FileChangeMessage(
                FileChangeType.CREATE, tempDirectory.resolve("rejected.txt"));

        try {
            assertThat(worker.enqueue(first)).isTrue();
            worker.stopAccepting();
            assertThat(worker.enqueue(rejected)).isFalse();
        } finally {
            worker.stopUploadExecutor();
        }
    }

    @Test
    void stoppingIntakeLinearizesWithConcurrentEnqueue() throws Exception {
        @SuppressWarnings("unchecked")
        BlockingQueue<FileChangeMessage> queue = mock(BlockingQueue.class);
        CountDownLatch offerEntered = new CountDownLatch(1);
        CountDownLatch releaseOffer = new CountDownLatch(1);
        when(queue.offer(any())).thenAnswer(invocation -> {
            offerEntered.countDown();
            releaseOffer.await();
            return true;
        });
        AuthenticationService authenticationService =
                mock(AuthenticationService.class);
        FileSyncWorker worker = new FileSyncWorker(
                queue,
                mock(FileServiceClient.class),
                authenticationService,
                new RemoteCallExecutor(authenticationService),
                new FileServiceProperties("user", "password", "device-1"),
                roots(tempDirectory),
                mock(ManifestService.class)
        );
        FileChangeMessage first = new FileChangeMessage(
                FileChangeType.CREATE, tempDirectory.resolve("first.txt"));
        FileChangeMessage rejected = new FileChangeMessage(
                FileChangeType.CREATE, tempDirectory.resolve("rejected.txt"));
        CountDownLatch stopStarted = new CountDownLatch(1);
        ExecutorService callers = Executors.newFixedThreadPool(2);

        try {
            Future<Boolean> enqueue = callers.submit(() -> worker.enqueue(first));
            assertThat(offerEntered.await(2, TimeUnit.SECONDS)).isTrue();
            Future<?> stop = callers.submit(() -> {
                stopStarted.countDown();
                worker.stopAccepting();
            });
            assertThat(stopStarted.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(stop.isDone()).isFalse();

            releaseOffer.countDown();
            assertThat(enqueue.get()).isTrue();
            stop.get();
            assertThat(worker.enqueue(rejected)).isFalse();
            verify(queue, times(1)).offer(any());
        } finally {
            releaseOffer.countDown();
            callers.shutdownNow();
            worker.stopUploadExecutor();
        }
    }

    private SyncApplicationRunner runner(
            AuthenticationService authenticationService,
            FileSyncWorker worker,
            ExecutorService executor,
            Duration timeout
    ) {
        return new SyncApplicationRunner(
                authenticationService,
                mock(ManifestService.class),
                roots(tempDirectory),
                mock(FileWatcherService.class),
                worker,
                executor,
                timeout
        );
    }

    private SyncRootsProperties roots(Path root) {
        SyncRootsProperties properties = new SyncRootsProperties();
        properties.setRoots(List.of(root));
        return properties;
    }
}
