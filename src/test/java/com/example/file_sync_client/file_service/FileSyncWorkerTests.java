package com.example.file_sync_client.file_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.Dto.FileChangeType;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.CompleteUploadRequest;
import com.example.file_sync_client.file_service.dto.FileStatus;
import com.example.file_sync_client.file_service.dto.UploadInitiationResponse;
import com.example.file_sync_client.file_service.dto.UploadCompletionResponse;
import com.example.file_sync_client.file_service.dto.UploadPartResponse;
import com.example.file_sync_client.file_service.dto.UploadRequest;
import com.example.file_sync_client.file_service.error.RemoteCallExecutor;
import com.example.file_sync_client.file_service.error.ServiceApiException;
import com.example.file_sync_client.file_service.error.ServiceApiException.FailureKind;
import com.example.file_sync_client.manifest.ManifestService;
import com.example.file_sync_client.manifest.SyncRootsProperties;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSyncWorkerTests {

    @TempDir
    private Path tempDirectory;

    @Test
    void zeroByteFileIsUnsupportedWithoutRemoteCall() throws IOException {
        Path file = Files.createFile(tempDirectory.resolve("empty.txt"));
        FileServiceClient client = mock(FileServiceClient.class);
        ManifestService manifestService = mock(ManifestService.class);
        FileSyncWorker worker = worker(client, manifestService);

        try {
            worker.uploadFile(file);
        } finally {
            worker.stopUploadExecutor();
        }

        verify(manifestService).markUnsupported(
                eq(file), eq("Zero-byte files are not supported by the service"));
        verifyNoInteractions(client);
    }

    @Test
    void lostInitiateResponseIsUnknownWithoutReplayOrAbort() throws IOException {
        Path file = tempDirectory.resolve("ambiguous-initiate.txt");
        Files.writeString(file, "payload");
        FileServiceClient client = mock(FileServiceClient.class);
        ManifestService manifestService = mock(ManifestService.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenThrow(new RuntimeException(new IOException("response lost")));
        FileSyncWorker worker = worker(client, manifestService);

        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("outcome is unknown");
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client).initiate(eq("Bearer test"), eq("test-device"), any());
        verify(client, never()).abort(any(), any());
        verify(client, never()).uploadPart(any(), any(), anyInt(), any());
        verify(client, never()).complete(any(), any(), any());
        verify(manifestService).markUnknown(
                eq(file), eq("Upload initiation response was lost"));
    }

    @Test
    void lostCompleteResponseIsUnknownWithoutReplayOrAbort() throws IOException {
        Path file = tempDirectory.resolve("ambiguous-complete.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        ManifestService manifestService = mock(ManifestService.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenReturn(new UploadPartResponse(
                        uploadId, 1, "etag", FileStatus.UPLOADING));
        when(client.complete(eq("Bearer test"), eq(uploadId), any()))
                .thenThrow(new RuntimeException(new IOException("response lost")));
        FileSyncWorker worker = worker(client, manifestService);

        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("outcome is unknown");
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client).initiate(eq("Bearer test"), eq("test-device"), any());
        verify(client).uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any());
        verify(client).complete(eq("Bearer test"), eq(uploadId), any());
        verify(client, never()).abort(any(), any());
        verify(manifestService).markUnknown(
                eq(file), eq("Upload completion response was lost"));
    }

    @Test
    void initiationProjectionFailureAbortsConfirmedUploadOnce() throws IOException {
        Path file = tempDirectory.resolve("initiation-projection.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        ManifestService manifestService = mock(ManifestService.class);
        IllegalStateException projectionFailure =
                new IllegalStateException("manifest initiation write failed");
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        doThrow(projectionFailure).when(manifestService)
                .markUploadInitiated(eq(file), any());
        when(client.abort("Bearer test", uploadId))
                .thenThrow(new IllegalStateException("abort also failed"));
        FileSyncWorker worker = worker(client, manifestService);

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isSameAs(projectionFailure);
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client, times(1)).abort("Bearer test", uploadId);
        verify(client, never()).uploadPart(any(), any(), anyInt(), any());
        verify(client, never()).complete(any(), any(), any());
    }

    @Test
    void completionProjectionFailureNeverAbortsConfirmedCompletion()
            throws IOException {
        Path file = tempDirectory.resolve("completion-projection.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        ManifestService manifestService = mock(ManifestService.class);
        UploadCompletionResponse completion = new UploadCompletionResponse(
                uploadId, "object/completed", 7L, "sha256:server",
                FileStatus.COMPLETED);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenReturn(new UploadPartResponse(
                        uploadId, 1, "etag", FileStatus.UPLOADING));
        when(client.complete(eq("Bearer test"), eq(uploadId), any()))
                .thenReturn(completion);
        doThrow(new IllegalStateException("manifest completion write failed"))
                .when(manifestService).markUploadCompleted(file, completion);
        FileSyncWorker worker = worker(client, manifestService);

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("persist completed upload");
        } finally {
            worker.stopUploadExecutor();
        }

        verify(manifestService).markUploadCompleting(file);
        verify(client).complete(eq("Bearer test"), eq(uploadId), any());
        verify(client, never()).abort(any(), any());
        verify(manifestService, never()).markUploadFailed(any(), any());
    }

    @Test
    void preCompletionMarkerFailureAbortsWithoutCallingComplete()
            throws IOException {
        Path file = tempDirectory.resolve("pre-completion-marker.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        ManifestService manifestService = mock(ManifestService.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenReturn(new UploadPartResponse(
                        uploadId, 1, "etag", FileStatus.UPLOADING));
        doThrow(new IllegalStateException("cannot persist completing marker"))
                .when(manifestService).markUploadCompleting(file);
        FileSyncWorker worker = worker(client, manifestService);

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasRootCauseMessage("cannot persist completing marker");
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client, never()).complete(any(), any(), any());
        verify(client, times(1)).abort("Bearer test", uploadId);
    }

    @Test
    void splitsFileIntoPartsNoLargerThanTwentyMebibytes() throws IOException {
        Path file = tempDirectory.resolve("large-file.bin");
        try (OutputStream output = Files.newOutputStream(file)) {
            output.write(new byte[FileSyncWorker.MAX_PART_SIZE_BYTES]);
            output.write(new byte[]{1, 2, 3});
        }

        FileSyncWorker worker = worker(
                mock(FileServiceClient.class), mock(ManifestService.class));
        List<byte[]> parts = worker.splitFile(file);

        assertThat(parts).isInstanceOf(CopyOnWriteArrayList.class);
        assertThat(parts).extracting(part -> part.length).containsExactly(
                FileSyncWorker.MAX_PART_SIZE_BYTES,
                3
        );
    }

    @Test
    void emptyFileProducesNoParts() throws IOException {
        Path file = Files.createFile(tempDirectory.resolve("empty.bin"));
        FileSyncWorker worker = worker(
                mock(FileServiceClient.class), mock(ManifestService.class));
        List<byte[]> parts = worker.splitFile(file);

        assertThat(parts).isEmpty();
    }

    @Test
    void rejectsSymlinkSwapWithoutRemoteCall() throws IOException {
        Path outside = Files.createDirectories(tempDirectory.resolveSibling(
                "outside-" + UUID.randomUUID()));
        Path outsideFile = outside.resolve("queued.txt");
        Path linkedDirectory = tempDirectory.resolve("linked-outside");
        Path link = linkedDirectory.resolve("queued.txt");
        Files.writeString(outsideFile, "outside payload");
        createDirectoryLink(linkedDirectory, outside);
        FileServiceClient client = mock(FileServiceClient.class);
        FileSyncWorker worker = worker(client, mock(ManifestService.class));

        try {
            assertThatThrownBy(() -> worker.uploadFile(link))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("safe snapshot");
            verifyNoInteractions(client);
        } finally {
            worker.stopUploadExecutor();
            Files.deleteIfExists(linkedDirectory);
            Files.deleteIfExists(outsideFile);
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void changingFileNeverInitiatesMixedSnapshot() throws IOException {
        Path file = tempDirectory.resolve("changing.txt");
        Files.writeString(file, "initial payload");
        FileServiceClient client = mock(FileServiceClient.class);
        AtomicBoolean mutate = new AtomicBoolean(true);
        FileSyncWorker worker = worker(
                client,
                mock(ManifestService.class),
                new RootConfinedSnapshotService.CaptureHooks() {
                    @Override
                    public void afterFirstRead(Path captured, Path pin)
                            throws IOException {
                        if (mutate.get()) {
                            Files.writeString(pin,
                                    "changed payload " + UUID.randomUUID());
                        }
                    }
                });

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("stable snapshot");
            verifyNoInteractions(client);
        } finally {
            worker.stopUploadExecutor();
        }
    }

    @Test
    void stableSourceUploadsOnlyAcceptedSnapshot() throws IOException {
        Path file = tempDirectory.resolve("source.txt");
        Files.writeString(file, "source-bytes-must-not-be-read");
        byte[] accepted = "accepted-snapshot".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        ManifestService manifestService = mock(ManifestService.class);
        RootConfinedSnapshotService snapshotService =
                mock(RootConfinedSnapshotService.class);
        when(snapshotService.capture(file)).thenReturn(
                new RootConfinedSnapshotService.ImmutableUploadSnapshot(
                        "logical.txt", "nested", "text/plain", accepted.length,
                        "sha256:accepted", List.of(accepted)));
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenReturn(new UploadPartResponse(
                        uploadId, 1, "etag", FileStatus.UPLOADING));
        when(client.complete(eq("Bearer test"), eq(uploadId), any()))
                .thenReturn(new UploadCompletionResponse(
                        uploadId, "object", accepted.length, "sha256:accepted",
                        FileStatus.COMPLETED));
        FileSyncWorker worker = worker(client, manifestService, snapshotService);

        try {
            worker.uploadFile(file);
        } finally {
            worker.stopUploadExecutor();
        }

        ArgumentCaptor<UploadRequest> request = ArgumentCaptor.forClass(UploadRequest.class);
        verify(client).initiate(eq("Bearer test"), eq("test-device"), request.capture());
        assertThat(request.getValue().fileName()).isEqualTo("logical.txt");
        assertThat(request.getValue().path()).isEqualTo("nested");
        verify(client).uploadPart("Bearer test", uploadId, 1, accepted);
    }

    @Test
    void abortNeverOvertakesPartPastLegacyDeadline() throws Exception {
        Path file = tempDirectory.resolve("multipart.bin");
        try (OutputStream output = Files.newOutputStream(file)) {
            output.write(new byte[FileSyncWorker.MAX_PART_SIZE_BYTES]);
            output.write(1);
        }
        UUID uploadId = UUID.randomUUID();
        CountDownLatch secondStarted = new CountDownLatch(1);
        CountDownLatch releaseSecond = new CountDownLatch(1);
        AtomicBoolean abortCalled = new AtomicBoolean();
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), anyInt(), any()))
                .thenAnswer(invocation -> {
                    int partNumber = invocation.getArgument(2);
                    if (partNumber == 1) {
                        assertThat(secondStarted.await(2, TimeUnit.SECONDS)).isTrue();
                        throw serviceFailure(400,
                                FailureKind.VALIDATION_OR_CONFLICT);
                    }
                    secondStarted.countDown();
                    try {
                        while (!releaseSecond.await(20, TimeUnit.MILLISECONDS)) {
                            // Deliberately remain in flight despite cancellation.
                        }
                        return new UploadPartResponse(
                                uploadId, 2, "etag", FileStatus.UPLOADING);
                    } catch (InterruptedException ignored) {
                        while (releaseSecond.getCount() > 0) {
                            Thread.onSpinWait();
                        }
                        return new UploadPartResponse(
                                uploadId, 2, "etag", FileStatus.UPLOADING);
                    }
                });
        when(client.abort("Bearer test", uploadId)).thenAnswer(invocation -> {
            abortCalled.set(true);
            return ResponseEntity.noContent().build();
        });
        FileSyncWorker worker = worker(client, mock(ManifestService.class));
        ExecutorService caller = Executors.newSingleThreadExecutor();
        java.util.concurrent.Future<?> upload = caller.submit(() -> {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class);
        });

        try {
            assertThat(secondStarted.await(2, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(2_200);
            assertThat(abortCalled).isFalse();
            releaseSecond.countDown();
            upload.get(2, TimeUnit.SECONDS);
            assertThat(abortCalled).isTrue();
        } finally {
            releaseSecond.countDown();
            caller.shutdownNow();
            worker.stopUploadExecutor();
        }
    }

    @Test
    void cancelledBeforeStartCountsAsSettledExactlyOnce() throws Exception {
        Path file = multipartFile("queued-cancel.bin");
        UUID uploadId = UUID.randomUUID();
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFailure = new CountDownLatch(1);
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenAnswer(invocation -> {
                    firstStarted.countDown();
                    releaseFailure.await();
                    throw serviceFailure(
                            400, FailureKind.VALIDATION_OR_CONFLICT);
                });
        when(client.abort("Bearer test", uploadId))
                .thenReturn(ResponseEntity.noContent().build());
        PauseAfterFirstExecutor singleUploadThread =
                new PauseAfterFirstExecutor();
        FileSyncWorker worker = worker(
                client, mock(ManifestService.class), singleUploadThread);
        ExecutorService caller = Executors.newSingleThreadExecutor();

        try {
            java.util.concurrent.Future<?> result = caller.submit(() -> {
                assertThatThrownBy(() -> worker.uploadFile(file))
                        .isInstanceOf(IOException.class);
            });
            assertThat(firstStarted.await(2, TimeUnit.SECONDS)).isTrue();
            long queueDeadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(2);
            while (singleUploadThread.getQueue().isEmpty()
                    && System.nanoTime() < queueDeadline) {
                Thread.onSpinWait();
            }
            assertThat(singleUploadThread.getQueue()).hasSize(1);
            releaseFailure.countDown();
            assertThat(singleUploadThread.firstTaskFinished.await(
                    2, TimeUnit.SECONDS)).isTrue();
            result.get(1, TimeUnit.SECONDS);
            verify(client, never()).uploadPart(
                    eq("Bearer test"), eq(uploadId), eq(2), any());
            verify(client, times(1)).abort("Bearer test", uploadId);
        } finally {
            releaseFailure.countDown();
            singleUploadThread.allowNextTask.countDown();
            caller.shutdownNow();
            worker.stopUploadExecutor();
        }
    }

    @Test
    void interruptedCallerWaitsForActivePartThenRestoresInterrupt()
            throws Exception {
        Path file = tempDirectory.resolve("interrupt.bin");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        CountDownLatch partStarted = new CountDownLatch(1);
        CountDownLatch releasePart = new CountDownLatch(1);
        AtomicBoolean abortCalled = new AtomicBoolean();
        AtomicBoolean interruptRestored = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenAnswer(invocation -> {
                    partStarted.countDown();
                    while (releasePart.getCount() > 0) {
                        try {
                            releasePart.await(20, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException ignored) {
                            // Model a transport that ignores Future cancellation.
                        }
                    }
                    return new UploadPartResponse(
                            uploadId, 1, "etag", FileStatus.UPLOADING);
                });
        when(client.abort("Bearer test", uploadId)).thenAnswer(invocation -> {
            abortCalled.set(true);
            return ResponseEntity.noContent().build();
        });
        FileSyncWorker worker = worker(client, mock(ManifestService.class));
        Thread caller = new Thread(() -> {
            try {
                worker.uploadFile(file);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                interruptRestored.set(Thread.currentThread().isInterrupted());
            }
        });

        try {
            caller.start();
            assertThat(partStarted.await(2, TimeUnit.SECONDS)).isTrue();
            caller.interrupt();
            Thread.sleep(2_200);
            assertThat(abortCalled).isFalse();
            releasePart.countDown();
            caller.join(2_000);
            assertThat(caller.isAlive()).isFalse();
            assertThat(failure.get()).isInstanceOf(IOException.class);
            assertThat(interruptRestored).isTrue();
            assertThat(abortCalled).isTrue();
        } finally {
            releasePart.countDown();
            caller.interrupt();
            worker.stopUploadExecutor();
        }
    }

    @Test
    void submitRejectionWaitsForAcceptedActivePartBeforeAbort()
            throws Exception {
        Path file = multipartFile("submit-rejection.bin");
        UUID uploadId = UUID.randomUUID();
        CountDownLatch partStarted = new CountDownLatch(1);
        CountDownLatch releasePart = new CountDownLatch(1);
        AtomicBoolean abortCalled = new AtomicBoolean();
        AtomicBoolean interruptRestored = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        RejectedExecutionException rejection =
                new RejectedExecutionException("deterministic rejection");
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenAnswer(invocation -> {
                    partStarted.countDown();
                    while (releasePart.getCount() > 0) {
                        try {
                            releasePart.await(20, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException ignored) {
                            // Model transport that outlives Future cancellation.
                        }
                    }
                    return new UploadPartResponse(
                            uploadId, 1, "etag", FileStatus.UPLOADING);
                });
        when(client.abort("Bearer test", uploadId)).thenAnswer(invocation -> {
            abortCalled.set(true);
            return ResponseEntity.noContent().build();
        });
        RejectAfterFirstExecutor rejectingExecutor =
                new RejectAfterFirstExecutor(rejection, true, partStarted);
        FileSyncWorker worker = worker(
                client, mock(ManifestService.class), rejectingExecutor);
        Thread caller = new Thread(() -> {
            try {
                worker.uploadFile(file);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                interruptRestored.set(Thread.currentThread().isInterrupted());
            }
        });

        try {
            caller.start();
            assertThat(rejectingExecutor.rejectionObserved.await(
                    2, TimeUnit.SECONDS)).isTrue();
            assertThat(partStarted.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(abortCalled).isFalse();
            releasePart.countDown();
            caller.join(2_000);
            assertThat(caller.isAlive()).isFalse();
            assertThat(rootCause(failure.get())).isSameAs(rejection);
            assertThat(interruptRestored).isTrue();
            verify(client, times(1)).abort("Bearer test", uploadId);
        } finally {
            releasePart.countDown();
            caller.interrupt();
            worker.stopUploadExecutor();
        }
    }

    @Test
    void executorShutdownBeforeFirstSubmitSettlesWithoutPartTraffic()
            throws IOException {
        Path file = Files.writeString(
                tempDirectory.resolve("executor-stopped.txt"), "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.abort("Bearer test", uploadId))
                .thenReturn(ResponseEntity.noContent().build());
        ExecutorService stoppedExecutor = Executors.newSingleThreadExecutor();
        stoppedExecutor.shutdownNow();
        FileSyncWorker worker = worker(
                client, mock(ManifestService.class), stoppedExecutor);

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasRootCauseInstanceOf(RejectedExecutionException.class);
            verify(client, never()).uploadPart(any(), any(), anyInt(), any());
            verify(client, times(1)).abort("Bearer test", uploadId);
        } finally {
            worker.stopUploadExecutor();
        }
    }

    @Test
    void initiatesUploadsPartsAndCompletesFile() throws IOException {
        Path file = tempDirectory.resolve("hello.txt");
        Files.writeString(file, "hello");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        AuthenticationService authenticationService = authenticationService();
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(new UploadInitiationResponse(
                        uploadId, "hello.txt", "files", FileStatus.INITIATED,
                        "hello.txt", null));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), anyInt(), any()))
                .thenAnswer(invocation -> new UploadPartResponse(
                        uploadId,
                        invocation.getArgument(2),
                        "etag",
                        FileStatus.UPLOADING
                ));
        UploadInitiationResponse initiation = new UploadInitiationResponse(
                uploadId, "object/initiated", "files", FileStatus.INITIATED,
                "server/hello.txt", "adjusted");
        UploadCompletionResponse completion = new UploadCompletionResponse(
                uploadId, "object/completed", 5L, "sha256:server",
                FileStatus.COMPLETED);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation);
        when(client.complete(eq("Bearer test"), eq(uploadId), any()))
                .thenReturn(completion);
        ManifestService manifestService = mock(ManifestService.class);
        FileSyncWorker worker = worker(
                client, authenticationService, manifestService);

        try {
            worker.uploadFile(file);
        } finally {
            worker.stopUploadExecutor();
        }

        ArgumentCaptor<UploadRequest> initiationRequest =
                ArgumentCaptor.forClass(UploadRequest.class);
        verify(client).initiate(
                eq("Bearer test"),
                eq("test-device"),
                initiationRequest.capture()
        );
        assertThat(initiationRequest.getValue().checksum())
                .isEqualTo("sha256:2cf24dba5fb0a30e26e83b2ac5b9e29e"
                        + "1b161e5c1fa7425e73043362938b9824");
        assertThat(initiationRequest.getValue().path()).isEmpty();
        assertThat(initiationRequest.getValue().fileName()).isEqualTo("hello.txt");
        verify(client).uploadPart("Bearer test", uploadId, 1,
                "hello".getBytes());
        verify(client).complete(
                "Bearer test",
                uploadId,
                new CompleteUploadRequest(
                        List.of(1),
                        initiationRequest.getValue().checksum()
                )
        );
        verify(authenticationService, times(3)).authorizationContext();
        verify(manifestService).markUploadInitiated(file, initiation);
        verify(manifestService).markUploadCompleted(file, completion);
    }

    @Test
    void retriesPartThreeTimesBeforeAbortingUpload() throws IOException {
        Path file = tempDirectory.resolve("failed.txt");
        Files.writeString(file, "cannot upload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        AuthenticationService authenticationService = authenticationService();
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(new UploadInitiationResponse(
                        uploadId, "failed.txt", "files", FileStatus.INITIATED,
                        "failed.txt", null));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenThrow(serviceFailure(500, FailureKind.TRANSIENT));
        when(client.abort("Bearer test", uploadId))
                .thenReturn(ResponseEntity.noContent().build());
        FileSyncWorker worker = worker(
                client, authenticationService, mock(ManifestService.class));

        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("Cannot upload file");
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client, times(FileSyncWorker.MAX_UPLOAD_ATTEMPTS))
                .uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any());
        verify(client).abort("Bearer test", uploadId);
        verify(client, never()).complete(any(), any(), any());
        verify(authenticationService,
                times(2 + FileSyncWorker.MAX_UPLOAD_ATTEMPTS))
                .authorizationContext();
    }

    @Test
    void terminalPartRejectionAbortsOnceWithoutCompleting() throws IOException {
        Path file = tempDirectory.resolve("bad-part.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenThrow(serviceFailure(
                        400, FailureKind.VALIDATION_OR_CONFLICT));
        ManifestService manifestService = mock(ManifestService.class);
        FileSyncWorker worker = worker(client, manifestService);

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasRootCauseInstanceOf(ServiceApiException.class);
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client).uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any());
        verify(client).abort("Bearer test", uploadId);
        verify(client, never()).complete(any(), any(), any());
        verify(manifestService).markUploadFailed(eq(file), any());
    }

    @Test
    void explicitCompletionRejectionAbortsOnce() throws IOException {
        Path file = tempDirectory.resolve("rejected-complete.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenReturn(new UploadPartResponse(
                        uploadId, 1, "etag", FileStatus.UPLOADING));
        when(client.complete(eq("Bearer test"), eq(uploadId), any()))
                .thenThrow(serviceFailure(
                        409, FailureKind.VALIDATION_OR_CONFLICT));
        FileSyncWorker worker = worker(client, mock(ManifestService.class));

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasRootCauseInstanceOf(ServiceApiException.class);
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client).complete(eq("Bearer test"), eq(uploadId), any());
        verify(client).abort("Bearer test", uploadId);
    }

    @Test
    void abortFailureDoesNotReplaceOriginalUploadFailure() throws IOException {
        Path file = tempDirectory.resolve("abort-fails.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        ServiceApiException partFailure = serviceFailure(
                404, FailureKind.NOT_FOUND);
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenThrow(partFailure);
        when(client.abort("Bearer test", uploadId))
                .thenThrow(new RuntimeException(new IOException("abort lost")));
        FileSyncWorker worker = worker(client, mock(ManifestService.class));

        try {
            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasRootCause(partFailure);
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client).abort("Bearer test", uploadId);
    }

    @Test
    void interruptionRestoresStatusCancelsPartAndAbortsOnce() throws Exception {
        Path file = tempDirectory.resolve("interrupted.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        CountDownLatch partStarted = new CountDownLatch(1);
        CountDownLatch releasePart = new CountDownLatch(1);
        FileServiceClient client = mock(FileServiceClient.class);
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenAnswer(invocation -> {
                    partStarted.countDown();
                    try {
                        releasePart.await();
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(exception);
                    }
                    throw new AssertionError("Part should have been cancelled");
                });
        FileSyncWorker worker = worker(client, mock(ManifestService.class));
        Thread uploadCaller = Thread.currentThread();
        ExecutorService interrupter = Executors.newSingleThreadExecutor();

        try {
            interrupter.submit(() -> {
                try {
                    if (!partStarted.await(2, TimeUnit.SECONDS)) {
                        throw new AssertionError("Part upload did not start");
                    }
                    uploadCaller.interrupt();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            });

            assertThatThrownBy(() -> worker.uploadFile(file))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("interrupted");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            verify(client).abort("Bearer test", uploadId);
            verify(client, never()).complete(any(), any(), any());
        } finally {
            Thread.interrupted();
            releasePart.countDown();
            interrupter.shutdownNow();
            worker.stopUploadExecutor();
        }
    }

    @Test
    void definiteAuthenticationRejectionRefreshesAndReplaysOnce()
            throws IOException {
        Path file = tempDirectory.resolve("refresh.txt");
        Files.writeString(file, "payload");
        UUID uploadId = UUID.randomUUID();
        FileServiceClient client = mock(FileServiceClient.class);
        AuthenticationService authenticationService = authenticationService();
        when(authenticationService.refreshAfterAuthenticationFailure(1))
                .thenReturn(new AuthenticationService.AuthorizationContext(
                        "Bearer refreshed", 2));
        when(client.initiate(eq("Bearer test"), eq("test-device"), any()))
                .thenThrow(serviceFailure(401, FailureKind.AUTHENTICATION));
        when(client.initiate(eq("Bearer refreshed"), eq("test-device"), any()))
                .thenReturn(initiation(uploadId, file));
        when(client.uploadPart(
                eq("Bearer test"), eq(uploadId), eq(1), any()))
                .thenReturn(new UploadPartResponse(
                        uploadId, 1, "etag", FileStatus.UPLOADING));
        FileSyncWorker worker = worker(
                client, authenticationService, mock(ManifestService.class));

        try {
            worker.uploadFile(file);
        } finally {
            worker.stopUploadExecutor();
        }

        verify(client).initiate(eq("Bearer test"), eq("test-device"), any());
        verify(client).initiate(
                eq("Bearer refreshed"), eq("test-device"), any());
        verify(authenticationService).refreshAfterAuthenticationFailure(1);
    }

    @Test
    void deleteEventProducesNoRemoteTraffic() {
        Path deletedFile = tempDirectory.resolve("documents/deleted.txt");
        FileServiceClient client = mock(FileServiceClient.class);
        FileSyncWorker worker = worker(
                client, mock(ManifestService.class));

        worker.process(new FileChangeMessage(FileChangeType.DELETE, deletedFile));

        verifyNoInteractions(client);
        worker.stopUploadExecutor();
    }

    @Test
    void fileServiceClientDeclaresNoDeleteOperation() {
        assertThat(List.of(FileServiceClient.class.getMethods()))
                .noneMatch(method -> method.getName().equals("delete"));
    }

    private AuthenticationService authenticationService() {
        AuthenticationService service = mock(AuthenticationService.class);
        when(service.authorizationHeader()).thenReturn("Bearer test");
        when(service.authorizationContext()).thenReturn(
                new AuthenticationService.AuthorizationContext("Bearer test", 1));
        return service;
    }

    private FileSyncWorker worker(
            FileServiceClient client,
            ManifestService manifestService
    ) {
        AuthenticationService authenticationService = authenticationService();
        return worker(client, authenticationService, manifestService);
    }

    private FileSyncWorker worker(
            FileServiceClient client,
            ManifestService manifestService,
            ExecutorService uploadExecutor
    ) {
        AuthenticationService authenticationService = authenticationService();
        return new FileSyncWorker(
                new ArrayBlockingQueue<>(1), client, authenticationService,
                new RemoteCallExecutor(authenticationService),
                new FileServiceProperties("user", "password", "test-device"),
                syncRootsProperties(), manifestService,
                new RootConfinedSnapshotService(syncRootsProperties()),
                uploadExecutor);
    }

    private Path multipartFile(String name) throws IOException {
        Path file = tempDirectory.resolve(name);
        try (OutputStream output = Files.newOutputStream(file)) {
            output.write(new byte[FileSyncWorker.MAX_PART_SIZE_BYTES]);
            output.write(1);
        }
        return file;
    }

    private FileSyncWorker worker(
            FileServiceClient client,
            ManifestService manifestService,
            RootConfinedSnapshotService snapshotService
    ) {
        AuthenticationService authenticationService = authenticationService();
        return new FileSyncWorker(
                new ArrayBlockingQueue<>(1), client, authenticationService,
                new RemoteCallExecutor(authenticationService),
                new FileServiceProperties("user", "password", "test-device"),
                syncRootsProperties(), manifestService, snapshotService);
    }

    private FileSyncWorker worker(
            FileServiceClient client,
            AuthenticationService authenticationService,
            ManifestService manifestService
    ) {
        return new FileSyncWorker(
                new ArrayBlockingQueue<>(1), client, authenticationService,
                new RemoteCallExecutor(authenticationService),
                new FileServiceProperties("user", "password", "test-device"),
                syncRootsProperties(), manifestService,
                new RootConfinedSnapshotService(syncRootsProperties()));
    }

    private FileSyncWorker worker(
            FileServiceClient client,
            ManifestService manifestService,
            RootConfinedSnapshotService.CaptureHooks snapshotObserver
    ) {
        return worker(client, authenticationService(), manifestService,
                snapshotObserver);
    }

    private FileSyncWorker worker(
            FileServiceClient client,
            AuthenticationService authenticationService,
            ManifestService manifestService,
            RootConfinedSnapshotService.CaptureHooks snapshotObserver
    ) {
        return new FileSyncWorker(
                new ArrayBlockingQueue<>(1),
                client,
                authenticationService,
                new RemoteCallExecutor(authenticationService),
                new FileServiceProperties("user", "password", "test-device"),
                syncRootsProperties(),
                manifestService,
                new RootConfinedSnapshotService(syncRootsProperties(), snapshotObserver)
        );
    }

    private ServiceApiException serviceFailure(
            int status,
            FailureKind kind
    ) {
        return new ServiceApiException(status, "TEST", "test failure", kind);
    }

    private Throwable rootCause(Throwable failure) {
        Throwable current = failure;
        while (current != null && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static final class RejectAfterFirstExecutor
            extends AbstractExecutorService {
        private final ExecutorService delegate = Executors.newSingleThreadExecutor();
        private final RejectedExecutionException rejection;
        private final boolean interruptOnReject;
        private final CountDownLatch acceptedPartStarted;
        private final AtomicInteger submissions = new AtomicInteger();
        private final CountDownLatch rejectionObserved = new CountDownLatch(1);

        private RejectAfterFirstExecutor(
                RejectedExecutionException rejection,
                boolean interruptOnReject,
                CountDownLatch acceptedPartStarted
        ) {
            this.rejection = rejection;
            this.interruptOnReject = interruptOnReject;
            this.acceptedPartStarted = acceptedPartStarted;
        }

        @Override
        public void execute(Runnable command) {
            if (submissions.getAndIncrement() == 0) {
                delegate.execute(command);
                return;
            }
            boolean interrupted = false;
            while (acceptedPartStarted.getCount() > 0) {
                try {
                    acceptedPartStarted.await();
                } catch (InterruptedException exception) {
                    interrupted = true;
                }
            }
            if (interruptOnReject) {
                Thread.currentThread().interrupt();
            } else if (interrupted) {
                Thread.currentThread().interrupt();
            }
            rejectionObserved.countDown();
            throw rejection;
        }

        @Override
        public void shutdown() {
            delegate.shutdown();
        }

        @Override
        public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        @Override
        public boolean isShutdown() {
            return delegate.isShutdown();
        }

        @Override
        public boolean isTerminated() {
            return delegate.isTerminated();
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit)
                throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }
    }

    private static final class PauseAfterFirstExecutor
            extends java.util.concurrent.ThreadPoolExecutor {
        private final AtomicBoolean first = new AtomicBoolean(true);
        private final CountDownLatch firstTaskFinished = new CountDownLatch(1);
        private final CountDownLatch allowNextTask = new CountDownLatch(1);

        private PauseAfterFirstExecutor() {
            super(1, 1, 0L, TimeUnit.MILLISECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<>());
        }

        @Override
        protected void afterExecute(Runnable task, Throwable failure) {
            try {
                if (first.compareAndSet(true, false)) {
                    firstTaskFinished.countDown();
                    boolean interrupted = false;
                    while (allowNextTask.getCount() > 0) {
                        try {
                            allowNextTask.await();
                        } catch (InterruptedException exception) {
                            interrupted = true;
                        }
                    }
                    if (interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            } finally {
                super.afterExecute(task, failure);
            }
        }
    }

    private UploadInitiationResponse initiation(UUID uploadId, Path file) {
        return new UploadInitiationResponse(
                uploadId,
                file.getFileName().toString(),
                "files",
                FileStatus.INITIATED,
                file.getFileName().toString(),
                null
        );
    }

    private SyncRootsProperties syncRootsProperties() {
        SyncRootsProperties properties = new SyncRootsProperties();
        properties.setRoots(List.of(tempDirectory));
        return properties;
    }

    private void createDirectoryLink(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (java.nio.file.FileSystemException exception) {
            if (!System.getProperty("os.name").toLowerCase().contains("win")) {
                throw exception;
            }
            Process process = new ProcessBuilder(
                    System.getenv("ComSpec"), "/c", "mklink", "/J",
                    link.toString(), target.toString())
                    .redirectErrorStream(true)
                    .start();
            try {
                if (process.waitFor() != 0) {
                    throw new IOException("Cannot create Windows test junction");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted creating test junction",
                        interrupted);
            }
        }
    }
}
