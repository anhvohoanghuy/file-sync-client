package com.example.file_sync_client.file_service;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.file_service.client.FileServiceClient;
import com.example.file_sync_client.file_service.dto.CompleteUploadRequest;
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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class FileSyncWorker implements Runnable {
    private static final Logger LOGGER = LogManager.getLogger(FileSyncWorker.class);

    public static final int MAX_PART_SIZE_BYTES = 20 * 1024 * 1024;
    public static final int UPLOAD_THREAD_COUNT = 4;
    public static final int MAX_UPLOAD_ATTEMPTS = 3;
    public static final int MAX_DELETE_ATTEMPTS = 3;

    private final BlockingQueue<FileChangeMessage> messageQueue;

    private final FileServiceClient fileServiceClient;
    private final AuthenticationService authenticationService;
    private final RemoteCallExecutor remoteCallExecutor;
    private final FileServiceProperties fileServiceProperties;
    private final SyncRootsProperties syncRootsProperties;
    private final ManifestService manifestService;
    private final ExecutorService uploadExecutor =
            Executors.newFixedThreadPool(UPLOAD_THREAD_COUNT);
    private final AtomicBoolean accepting = new AtomicBoolean(true);

    @Autowired
    public FileSyncWorker(
            BlockingQueue<FileChangeMessage> messageQueue,
            FileServiceClient fileServiceClient,
            AuthenticationService authenticationService,
            RemoteCallExecutor remoteCallExecutor,
            FileServiceProperties fileServiceProperties,
            SyncRootsProperties syncRootsProperties,
            ManifestService manifestService
    ) {
        this.messageQueue = messageQueue;
        this.fileServiceClient = fileServiceClient;
        this.authenticationService = authenticationService;
        this.remoteCallExecutor = remoteCallExecutor;
        this.fileServiceProperties = fileServiceProperties;
        this.syncRootsProperties = syncRootsProperties;
        this.manifestService = manifestService;
    }

    /** Compatibility constructor retained for focused lifecycle tests. */
    public FileSyncWorker(
            BlockingQueue<FileChangeMessage> messageQueue,
            FileServiceClient fileServiceClient,
            AuthenticationService authenticationService,
            FileServiceProperties fileServiceProperties,
            SyncRootsProperties syncRootsProperties
    ) {
        this(messageQueue, fileServiceClient, authenticationService,
                new RemoteCallExecutor(authenticationService),
                fileServiceProperties, syncRootsProperties, null);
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
        while (!Thread.currentThread().isInterrupted()) {
            try {
                process(messageQueue.take());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                LOGGER.info("File sync worker was interrupted and will stop");
                break;
            }
        }
    }

    private void process(FileChangeMessage message) {
        try {
            switch (message.type()) {
                case CREATE, MODIFY -> uploadFile(message.path());
                case DELETE -> deleteRemoteFile(message.path());
                case RESCAN_DIRECTORY -> rescanDirectory(message.path());
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.error("Cannot process {} event for {}", message.type(),
                    message.path(), exception);
        }
    }

    public void uploadFile(Path path) throws IOException {
        if (Files.size(path) == 0) {
            requireManifestService().markUnsupported(
                    path, "Zero-byte files are not supported by the service");
            return;
        }
        CopyOnWriteArrayList<byte[]> parts = splitFile(path);
        String checksum = checksum(parts);
        UUID fileUploadId;
        try {
            fileUploadId = initiateFileUpload(path, checksum);
        } catch (RemoteCallException exception) {
            if (exception.outcome() == Outcome.UNKNOWN) {
                requireManifestService().markUnknown(
                        path, "Upload initiation response was lost");
                throw new IOException(
                        "Upload initiation outcome is unknown: " + path,
                        exception);
            }
            throw new IOException("Cannot initiate file upload: " + path,
                    exception);
        }

        try {
            List<Integer> uploadedPartNumbers = uploadParts(fileUploadId, parts);
            try {
                remoteCallExecutor.execute(
                        OperationSafety.NON_IDEMPOTENT,
                        authorization -> fileServiceClient.complete(
                                authorization,
                                fileUploadId,
                                new CompleteUploadRequest(
                                        uploadedPartNumbers, checksum))
                );
            } catch (RemoteCallException exception) {
                if (exception.outcome() == Outcome.UNKNOWN) {
                    requireManifestService().markUnknown(
                            path, "Upload completion response was lost");
                    throw new AmbiguousCompletionException(exception);
                }
                throw exception;
            }
        } catch (AmbiguousCompletionException exception) {
            throw new IOException(
                    "Upload completion outcome is unknown: " + path,
                    exception.getCause());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            abortQuietly(fileUploadId);
            throw new IOException("Upload was interrupted: " + path, exception);
        } catch (ExecutionException | RuntimeException exception) {
            abortQuietly(fileUploadId);
            Throwable cause = exception instanceof ExecutionException
                    && exception.getCause() != null
                    ? exception.getCause() : exception;
            throw new IOException("Cannot upload file: " + path, cause);
        }
    }

    private UUID initiateFileUpload(Path path, String checksum)
            throws IOException {
        String contentType = Files.probeContentType(path);
        if (contentType == null) {
            contentType = "application/octet-stream";
        }

        String relativePath = relativePath(path);
        int lastSlash = relativePath.lastIndexOf('/');
        String relativeDirectory = lastSlash < 0
                ? "" : relativePath.substring(0, lastSlash);
        UploadRequest request = new UploadRequest(
                relativeDirectory,
                path.getFileName().toString(),
                Files.size(path),
                contentType,
                checksum
        );

        try {
            UploadInitiationResponse initiation = remoteCallExecutor.execute(
                    OperationSafety.NON_IDEMPOTENT,
                    authorization -> fileServiceClient.initiate(
                            authorization,
                            fileServiceProperties.deviceId(),
                            request)
            );
            return Objects.requireNonNull(
                    initiation.fileUploadId(),
                    "The initiate response did not contain fileUploadId"
            );
        } catch (RemoteCallException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IOException("Cannot initiate file upload: " + path,
                    exception);
        }
    }

    private ManifestService requireManifestService() {
        if (manifestService == null) {
            throw new IllegalStateException("ManifestService is required");
        }
        return manifestService;
    }

    private static final class AmbiguousCompletionException
            extends RuntimeException {
        private AmbiguousCompletionException(Throwable cause) {
            super(cause);
        }
    }

    private List<Integer> uploadParts(
            UUID fileUploadId,
            List<byte[]> parts
    ) throws InterruptedException, ExecutionException {
        List<Future<Integer>> uploads = new ArrayList<>(parts.size());
        for (int index = 0; index < parts.size(); index++) {
            int partNumber = index + 1;
            byte[] data = parts.get(index);
            uploads.add(uploadExecutor.submit(() -> uploadPartWithRetry(
                    fileUploadId, partNumber, data)));
        }

        try {
            List<Integer> uploadedPartNumbers = new ArrayList<>(parts.size());
            for (Future<Integer> upload : uploads) {
                uploadedPartNumbers.add(upload.get());
            }
            return uploadedPartNumbers;
        } catch (InterruptedException | ExecutionException exception) {
            cancel(uploads);
            throw exception;
        }
    }

    private int uploadPartWithRetry(
            UUID fileUploadId,
            int partNumber,
            byte[] data
    ) {
        RuntimeException lastFailure = null;
        for (int attempt = 1; attempt <= MAX_UPLOAD_ATTEMPTS; attempt++) {
            try {
                UploadPartResponse response = fileServiceClient.uploadPart(
                        authenticationService.authorizationHeader(),
                        fileUploadId,
                        partNumber,
                        data
                );
                if (response.partNumber() != partNumber) {
                    throw new IllegalStateException(
                            "Uploaded part " + partNumber
                                    + " but server returned "
                                    + response.partNumber()
                    );
                }
                return partNumber;
            } catch (RuntimeException exception) {
                lastFailure = exception;
                LOGGER.warn(
                        "Cannot upload part {} for upload {} (attempt {}/{})",
                        partNumber, fileUploadId, attempt, MAX_UPLOAD_ATTEMPTS,
                        exception);
            }
        }

        throw new IllegalStateException(
                "Cannot upload part " + partNumber + " after "
                        + MAX_UPLOAD_ATTEMPTS + " attempts",
                lastFailure
        );
    }

    private String checksum(List<byte[]> parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            parts.forEach(digest::update);
            return "sha256:" + HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private void cancel(List<Future<Integer>> uploads) {
        uploads.forEach(upload -> upload.cancel(true));
    }

    private void abortQuietly(UUID fileUploadId) {
        if (fileUploadId == null) {
            return;
        }
        try {
            fileServiceClient.abort(
                    authenticationService.authorizationHeader(),
                    fileUploadId
            );
        } catch (RuntimeException abortFailure) {
            LOGGER.warn("Cannot abort upload {}", fileUploadId, abortFailure);
        }
    }

    public CopyOnWriteArrayList<byte[]> splitFile(Path path) throws IOException {
        Objects.requireNonNull(path, "path must not be null");
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Path is not a regular file: " + path);
        }

        CopyOnWriteArrayList<byte[]> parts = new CopyOnWriteArrayList<>();
        try (InputStream input = Files.newInputStream(path)) {
            byte[] data;
            while ((data = input.readNBytes(MAX_PART_SIZE_BYTES)).length > 0) {
                parts.add(data);
            }
        }
        return parts;
    }

    public void deleteRemoteFile(Path path) throws IOException {
        String relativePath = relativePath(path);
        RuntimeException lastFailure = null;

        for (int attempt = 1; attempt <= MAX_DELETE_ATTEMPTS; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IOException("Delete was interrupted: " + path);
            }

            try {
                fileServiceClient.delete(
                        authenticationService.authorizationHeader(),
                        fileServiceProperties.deviceId(),
                        relativePath
                );
                return;
            } catch (RuntimeException exception) {
                lastFailure = exception;
                LOGGER.warn(
                        "Cannot delete remote file {} (attempt {}/{})",
                        relativePath, attempt, MAX_DELETE_ATTEMPTS, exception);
            }
        }

        throw new IOException(
                "Cannot delete remote file " + relativePath + " after "
                        + MAX_DELETE_ATTEMPTS + " attempts",
                lastFailure
        );
    }

    private String relativePath(Path path) throws IOException {
        Path normalizedPath = path.toAbsolutePath().normalize();
        Optional<Path> root = syncRootsProperties.getRoots().stream()
                .map(configuredRoot -> configuredRoot.toAbsolutePath().normalize())
                .filter(normalizedPath::startsWith)
                .max((left, right) -> Integer.compare(
                        left.getNameCount(), right.getNameCount()));

        if (root.isEmpty()) {
            throw new IOException(
                    "Path is outside the configured sync roots: " + path);
        }
        return root.get().relativize(normalizedPath)
                .toString().replace('\\', '/');
    }

    /** Add any remote reconciliation work here. */
    public void rescanDirectory(Path path) {
    }

    @PreDestroy
    public void stopUploadExecutor() {
        uploadExecutor.shutdownNow();
    }
}
