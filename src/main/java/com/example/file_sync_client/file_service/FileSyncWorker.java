package com.example.file_sync_client.file_service;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.CompleteUploadRequest;
import com.example.file_sync_client.file_service.dto.UploadCompletionResponse;
import com.example.file_sync_client.file_service.dto.UploadInitiationResponse;
import com.example.file_sync_client.file_service.dto.UploadPartResponse;
import com.example.file_sync_client.file_service.dto.UploadRequest;
import com.example.file_sync_client.file_service.error.RemoteCallExecutor;
import com.example.file_sync_client.file_service.error.RemoteCallExecutor.OperationSafety;
import com.example.file_sync_client.file_service.error.RemoteCallExecutor.Outcome;
import com.example.file_sync_client.file_service.error.RemoteCallExecutor.RemoteCallException;
import com.example.file_sync_client.manifest.ManifestService;
import com.example.file_sync_client.manifest.SyncRootsProperties;
import jakarta.annotation.PreDestroy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class FileSyncWorker implements Runnable {
    private static final Logger LOGGER = LogManager.getLogger(FileSyncWorker.class);

    public static final int MAX_PART_SIZE_BYTES = 20 * 1024 * 1024;
    public static final int UPLOAD_THREAD_COUNT = 4;
    public static final int MAX_UPLOAD_ATTEMPTS = 3;

    private final BlockingQueue<FileChangeMessage> messageQueue;

    private final FileServiceClient fileServiceClient;
    private final AuthenticationService authenticationService;
    private final RemoteCallExecutor remoteCallExecutor;
    private final FileServiceProperties fileServiceProperties;
    private final ManifestService manifestService;
    private final RootConfinedSnapshotService snapshotService;
    private final ExecutorService uploadExecutor;
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private volatile UploadProgress currentProgress;
    public UploadProgress.Snapshot uploadProgress(){var current=currentProgress;return current==null?null:current.snapshot();}

    @Autowired
    public FileSyncWorker(
            BlockingQueue<FileChangeMessage> messageQueue,
            FileServiceClient fileServiceClient,
            AuthenticationService authenticationService,
            RemoteCallExecutor remoteCallExecutor,
            FileServiceProperties fileServiceProperties,
            SyncRootsProperties syncRootsProperties,
            ManifestService manifestService,
            RootConfinedSnapshotService snapshotService
    ) {
        this(messageQueue, fileServiceClient, authenticationService,
                remoteCallExecutor, fileServiceProperties, syncRootsProperties,
                manifestService, snapshotService,
                Executors.newFixedThreadPool(UPLOAD_THREAD_COUNT));
    }

    public FileSyncWorker(
            BlockingQueue<FileChangeMessage> messageQueue,
            FileServiceClient fileServiceClient,
            AuthenticationService authenticationService,
            RemoteCallExecutor remoteCallExecutor,
            FileServiceProperties fileServiceProperties,
            SyncRootsProperties syncRootsProperties,
            ManifestService manifestService
    ) {
        this(messageQueue, fileServiceClient, authenticationService,
                remoteCallExecutor, fileServiceProperties, syncRootsProperties,
                manifestService, new RootConfinedSnapshotService(syncRootsProperties));
    }

    FileSyncWorker(
            BlockingQueue<FileChangeMessage> messageQueue,
            FileServiceClient fileServiceClient,
            AuthenticationService authenticationService,
            RemoteCallExecutor remoteCallExecutor,
            FileServiceProperties fileServiceProperties,
            SyncRootsProperties syncRootsProperties,
            ManifestService manifestService,
            RootConfinedSnapshotService snapshotService,
            ExecutorService uploadExecutor
    ) {
        this.messageQueue = Objects.requireNonNull(messageQueue);
        this.fileServiceClient = Objects.requireNonNull(fileServiceClient);
        this.authenticationService = Objects.requireNonNull(authenticationService);
        this.remoteCallExecutor = Objects.requireNonNull(remoteCallExecutor);
        this.fileServiceProperties = Objects.requireNonNull(fileServiceProperties);
        this.manifestService = Objects.requireNonNull(manifestService);
        this.snapshotService = Objects.requireNonNull(snapshotService);
        this.uploadExecutor = Objects.requireNonNull(uploadExecutor);
    }

    public boolean enqueue(FileChangeMessage message) {
        synchronized (accepting) {
            if (!accepting.get()) {
                LOGGER.debug(
                        "File sync intake is closed; rejecting {} event for {}",
                        message.type(), message.path()
                );
                return false;
            }
            boolean accepted = messageQueue.offer(message);
            if (!accepted) {
                LOGGER.warn("Queue is full; cannot enqueue {} event for {}",
                        message.type(), message.path());
            }
            return accepted;
        }
    }

    public void stopAccepting() {
        synchronized (accepting) {
            accepting.set(false);
        }
    }

    @Override
    public void run() {
        while (!Thread.currentThread().isInterrupted()&&!authenticationService.isRevoked()) {
            try {
                process(messageQueue.take());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                LOGGER.info("File sync worker was interrupted and will stop");
                break;
            }
        }
        if(authenticationService.isRevoked()){stopAccepting();LOGGER.warn("Session revoked; file synchronization stopped");}
    }

    void process(FileChangeMessage message) {
        try {
            switch (message.type()) {
                case CREATE, MODIFY -> uploadFile(message.path());
                case DELETE -> LOGGER.debug(
                        "Remote deletion is unsupported; retaining pending state for {}",
                        message.path());
                case RESCAN_DIRECTORY -> rescanDirectory(message.path());
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.error("Cannot process {} event for {}", message.type(),
                    message.path(), exception);
        }
    }

    public void uploadFile(Path path) throws IOException {
        if(authenticationService.isRevoked())throw new IOException("Session revoked; synchronization stopped");
        RootConfinedSnapshotService.ImmutableUploadSnapshot snapshot =
                snapshotService.capture(path);
        if (snapshot.size() == 0) {
            requireManifestService().markUnsupported(
                    path, "Zero-byte files are not supported by the service");
            return;
        }
        List<byte[]> parts = snapshot.parts();
        String checksum = snapshot.checksum();
        UploadInitiationResponse initiation;
        try {
            initiation = initiateFileUpload(path, snapshot);
        } catch (RemoteCallException exception) {
            if (exception.outcome() == Outcome.UNKNOWN) {
                markUnknownPreservingFailure(
                        path, "Upload initiation response was lost", exception);
                throw new IOException(
                        "Upload initiation outcome is unknown: " + path,
                        exception);
            }
            markUploadFailedQuietly(path);
            throw new IOException("Cannot initiate file upload: " + path,
                    exception);
        } catch (IOException | RuntimeException exception) {
            markUploadFailedQuietly(path);
            throw exception;
        }
        UUID fileUploadId = initiation.fileUploadId();

        try {
            requireManifestService().markUploadInitiated(path, initiation);
        } catch (RuntimeException projectionFailure) {
            abortQuietly(fileUploadId);
            markUploadFailedQuietly(path);
            throw projectionFailure;
        }

        UploadProgress progress=new UploadProgress(path.getFileName().toString(),parts);
        currentProgress=progress;
        try {
        List<Integer> uploadedPartNumbers;
        try {
            uploadedPartNumbers = uploadParts(fileUploadId, parts,progress);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            abortQuietly(fileUploadId);
            markUploadFailedQuietly(path);
            throw new IOException("Upload was interrupted: " + path, exception);
        } catch (ExecutionException | RuntimeException exception) {
            abortQuietly(fileUploadId);
            markUploadFailedQuietly(path);
            Throwable cause = exception instanceof ExecutionException
                    && exception.getCause() != null
                    ? exception.getCause() : exception;
            throw new IOException("Cannot upload file: " + path, cause);
        }

        try {
            progress.verifying();
            requireManifestService().markUploadCompleting(path);
        } catch (RuntimeException projectionFailure) {
            abortQuietly(fileUploadId);
            markUploadFailedQuietly(path);
            throw new IOException(
                    "Cannot persist upload completion marker: " + path,
                    projectionFailure);
        }

        UploadCompletionResponse completion;
        try {
            completion = remoteCallExecutor.execute(
                    OperationSafety.NON_IDEMPOTENT,
                    authorization -> fileServiceClient.complete(
                            authorization,
                            fileUploadId,
                            new CompleteUploadRequest(
                                    uploadedPartNumbers, checksum))
            );
        } catch (RemoteCallException exception) {
            if (exception.outcome() == Outcome.UNKNOWN) {
                markUnknownPreservingFailure(
                        path, "Upload completion response was lost", exception);
                throw new IOException(
                        "Upload completion outcome is unknown: " + path,
                        exception);
            }
            abortQuietly(fileUploadId);
            markUploadFailedQuietly(path);
            throw new IOException("Cannot upload file: " + path, exception);
        } catch (RuntimeException exception) {
            abortQuietly(fileUploadId);
            markUploadFailedQuietly(path);
            throw new IOException("Cannot upload file: " + path, exception);
        }

        try {
            requireManifestService().markUploadCompleted(path, completion);
        } catch (RuntimeException projectionFailure) {
            throw new IOException(
                    "Cannot persist completed upload: " + path,
                    projectionFailure);
        }
        } finally { if(currentProgress==progress)currentProgress=null; }
    }

    private UploadInitiationResponse initiateFileUpload(
            Path path,
            RootConfinedSnapshotService.ImmutableUploadSnapshot snapshot
    )
            throws IOException {
        UploadRequest request = new UploadRequest(
                snapshot.relativeDirectory(),
                snapshot.fileName(),
                snapshot.size(),
                snapshot.contentType(),
                snapshot.checksum()
        );

        try {
            UploadInitiationResponse initiation = remoteCallExecutor.execute(
                    OperationSafety.NON_IDEMPOTENT,
                    authorization -> fileServiceClient.initiate(
                            authorization,
                            fileServiceProperties.deviceId(),
                            request)
            );
            Objects.requireNonNull(initiation.fileUploadId(),
                    "The initiate response did not contain fileUploadId"
            );
            return initiation;
        } catch (RemoteCallException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IOException("Cannot initiate file upload: " + path,
                    exception);
        }
    }

    private ManifestService requireManifestService() {
        return manifestService;
    }

    private List<Integer> uploadParts(
            UUID fileUploadId,
            List<byte[]> parts,
            UploadProgress progress
    ) throws InterruptedException, ExecutionException {
        PartSettlement settlement = new PartSettlement(parts.size());
        List<PartSubmission> uploads = new ArrayList<>(parts.size());
        for (int index = 0; index < parts.size(); index++) {
            uploads.add(new PartSubmission(settlement));
        }
        for (int index = 0; index < parts.size(); index++) {
            int partNumber = index + 1;
            byte[] data = parts.get(index);
            PartSubmission submission = uploads.get(index);
            try {
                Future<Integer> future = uploadExecutor.submit(() -> {
                    if (!submission.start()) {
                        throw new InterruptedException(
                                "Upload part was cancelled before start");
                    }
                    progress.mark(partNumber,"active");
                    try {
                        int result=uploadPart(fileUploadId, partNumber, data, settlement);
                        progress.mark(partNumber,"done");return result;
                    } catch(RuntimeException failure) {
                        progress.mark(partNumber,"failed");throw failure;
                    } finally {
                        submission.settleStarted();
                    }
                });
                submission.attach(future);
            } catch (RuntimeException submissionFailure) {
                cancelAndAwait(uploads, settlement);
                throw submissionFailure;
            }
        }

        try {
            List<Integer> uploadedPartNumbers = new ArrayList<>(parts.size());
            for (PartSubmission upload : uploads) {
                uploadedPartNumbers.add(upload.future().get());
            }
            return uploadedPartNumbers;
        } catch (InterruptedException | ExecutionException exception) {
            cancelAndAwait(uploads, settlement);
            throw exception;
        }
    }

    private void cancelAndAwait(
            List<PartSubmission> uploads,
            PartSettlement settlement
    ) {
        settlement.cancelNewAttempts();
        uploads.forEach(PartSubmission::cancel);
        settlement.awaitAllUninterruptibly();
    }

    private int uploadPart(
            UUID fileUploadId,
            int partNumber,
            byte[] data,
            PartSettlement settlement
    ) {
        UploadPartResponse response = remoteCallExecutor.execute(
                OperationSafety.IDEMPOTENT,
                authorization -> {
                    settlement.beginRemoteAttempt();
                    try {
                        return fileServiceClient.uploadPart(
                                authorization,
                                fileUploadId,
                                partNumber,
                                data
                        );
                    } finally {
                        settlement.endRemoteAttempt();
                    }
                }
        );
        if (response.partNumber() != partNumber) {
            throw new IllegalStateException(
                    "Uploaded part " + partNumber
                            + " but server returned "
                            + response.partNumber()
            );
        }
        return partNumber;
    }

    private void abortQuietly(UUID fileUploadId) {
        if (fileUploadId == null) {
            return;
        }
        try {
            remoteCallExecutor.execute(
                    OperationSafety.BEST_EFFORT_CLEANUP,
                    authorization -> fileServiceClient.abort(
                            authorization, fileUploadId)
            );
        } catch (RuntimeException abortFailure) {
            LOGGER.warn("Cannot abort upload {}", fileUploadId, abortFailure);
        }
    }

    private void markUploadFailedQuietly(Path path) {
        try {
            requireManifestService().markUploadFailed(path, Instant.now());
        } catch (RuntimeException manifestFailure) {
            LOGGER.warn("Cannot persist failed upload state for {}", path,
                    manifestFailure);
        }
    }

    private void markUnknownPreservingFailure(
            Path path,
            String safeReason,
            RuntimeException primaryFailure
    ) {
        try {
            requireManifestService().markUnknown(path, safeReason);
        } catch (RuntimeException manifestFailure) {
            primaryFailure.addSuppressed(manifestFailure);
        }
    }

    public CopyOnWriteArrayList<byte[]> splitFile(Path path) throws IOException {
        return new CopyOnWriteArrayList<>(snapshotService.capture(path).parts());
    }

    /** Add any remote reconciliation work here. */
    public void rescanDirectory(Path path) {
    }

    @PreDestroy
    public void stopUploadExecutor() {
        uploadExecutor.shutdownNow();
    }

    private enum SubmissionState {
        QUEUED,
        STARTED,
        SETTLED
    }

    private static final class PartSubmission {
        private final AtomicReference<SubmissionState> state =
                new AtomicReference<>(SubmissionState.QUEUED);
        private final PartSettlement settlement;
        private volatile Future<Integer> future;

        private PartSubmission(PartSettlement settlement) {
            this.settlement = settlement;
        }

        private void attach(Future<Integer> future) {
            this.future = future;
        }

        private Future<Integer> future() {
            return future;
        }

        private boolean start() {
            return state.compareAndSet(
                    SubmissionState.QUEUED, SubmissionState.STARTED);
        }

        private void cancel() {
            if (state.compareAndSet(
                    SubmissionState.QUEUED, SubmissionState.SETTLED)) {
                settlement.wrapperSettled();
            }
            Future<Integer> attached = future;
            if (attached != null) {
                attached.cancel(true);
            }
        }

        private void settleStarted() {
            if (state.compareAndSet(
                    SubmissionState.STARTED, SubmissionState.SETTLED)) {
                settlement.wrapperSettled();
            }
        }
    }

    private static final class PartSettlement {
        private final CountDownLatch wrappers;
        private boolean cancelled;
        private int activeRemoteAttempts;

        private PartSettlement(int submissions) {
            wrappers = new CountDownLatch(submissions);
        }

        private synchronized void cancelNewAttempts() {
            cancelled = true;
            notifyAll();
        }

        private synchronized void beginRemoteAttempt()
                throws InterruptedException {
            if (cancelled) {
                throw new InterruptedException("Upload part was cancelled");
            }
            activeRemoteAttempts++;
        }

        private synchronized void endRemoteAttempt() {
            activeRemoteAttempts--;
            notifyAll();
        }

        private void wrapperSettled() {
            wrappers.countDown();
        }

        private void awaitAllUninterruptibly() {
            boolean interrupted = false;
            while (wrappers.getCount() > 0) {
                try {
                    wrappers.await();
                } catch (InterruptedException exception) {
                    interrupted = true;
                }
            }
            synchronized (this) {
                while (activeRemoteAttempts > 0) {
                    try {
                        wait();
                    } catch (InterruptedException exception) {
                        interrupted = true;
                    }
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

}
