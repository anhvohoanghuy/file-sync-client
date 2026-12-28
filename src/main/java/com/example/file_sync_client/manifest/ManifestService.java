package com.example.file_sync_client.manifest;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.Dto.FileChangeType;
import com.example.file_sync_client.entity.SyncEntry;
import com.example.file_sync_client.entity.SyncEntryType;
import com.example.file_sync_client.entity.SyncRoot;
import com.example.file_sync_client.entity.SyncStatus;
import com.example.file_sync_client.file_service.dto.UploadCompletionResponse;
import com.example.file_sync_client.file_service.dto.UploadInitiationResponse;
import com.example.file_sync_client.repo.SyncEntryRepository;
import com.example.file_sync_client.repo.SyncRootRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Service
public class ManifestService {
    private final SyncRootsProperties properties;
    private final SyncRootRepository rootRepository;
    private final SyncEntryRepository entryRepository;

    public ManifestService(
            SyncRootsProperties properties,
            SyncRootRepository rootRepository,
            SyncEntryRepository entryRepository
    ) {
        this.properties = properties;
        this.rootRepository = rootRepository;
        this.entryRepository = entryRepository;
    }

    @Transactional
    public List<FileChangeMessage> reconcileConfiguredRoots() throws IOException {
        List<FileChangeMessage> messages = new ArrayList<>();
        for (Path root : properties.getRoots()) {
            messages.addAll(reconcileRoot(root));
        }
        return messages;
    }

    @Transactional
    public List<FileChangeMessage> handleFilesystemEvent(
            FileChangeType type,
            Path path
    ) throws IOException {
        if (type == FileChangeType.RESCAN_DIRECTORY) {
            return findRootFor(path)
                    .map(root -> reconcileRootUnchecked(
                            Path.of(root.getAbsolutePath())))
                    .orElseGet(List::of);
        }

        Optional<SyncRoot> root = findRootFor(path);
        if (root.isEmpty()) {
            return List.of();
        }

        Path rootPath = Path.of(root.get().getAbsolutePath());
        String relativePath = relativePath(rootPath, path);
        if (relativePath.isEmpty()) {
            return List.of();
        }

        Optional<SyncEntry> existing = entryRepository
                .findByRootIdAndRelativePath(root.get().getId(), relativePath);
        Instant now = Instant.now();

        if (type == FileChangeType.DELETE) {
            if (existing.isEmpty()) {
                return List.of();
            }
            SyncEntry entry = existing.get();
            entry.markPendingDelete(now);
            entryRepository.save(entry);
            return entry.getEntryType() == SyncEntryType.FILE
                    ? List.of(new FileChangeMessage(FileChangeType.DELETE, path))
                    : List.of();
        }

        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(path)) {
            return List.of();
        }

        FileMetadata metadata = readMetadata(path);
        SyncEntry entry = existing.orElseGet(() -> new SyncEntry(
                root.get(), relativePath, path.getFileName().toString(),
                metadata.entryType(), metadata.sizeBytes(),
                metadata.modifiedAt(), now));

        boolean changed = existing.isEmpty() || differs(entry, metadata);
        if (changed) {
            entry.refresh(path.getFileName().toString(), metadata.entryType(),
                    metadata.sizeBytes(), metadata.modifiedAt(), now);
        }
        entryRepository.save(entry);

        return metadata.entryType() == SyncEntryType.FILE
                ? List.of(new FileChangeMessage(type, path))
                : List.of();
    }

    @Transactional
    public void markUnsupported(Path path, String safeReason) {
        markStatus(path, SyncStatus.UNSUPPORTED);
    }

    @Transactional
    public void markUnknown(Path path, String safeReason) {
        markStatus(path, SyncStatus.UNKNOWN);
    }

    @Transactional
    public void markUploadInitiated(
            Path path,
            UploadInitiationResponse response
    ) {
        SyncEntry entry = requireEntry(path);
        entry.markUploadInitiated(
                response.fileUploadId(),
                response.objectKey(),
                response.relativePath(),
                response.status() == null ? null : response.status().name(),
                response.warning(),
                Instant.now()
        );
        entryRepository.save(entry);
    }

    @Transactional
    public void markUploadCompleted(
            Path path,
            UploadCompletionResponse response
    ) {
        SyncEntry entry = requireEntry(path);
        Instant now = Instant.now();
        entry.markUploadCompleted(
                response.fileUploadId(),
                response.objectKey(),
                response.checksum(),
                response.status() == null ? null : response.status().name(),
                now
        );
        entryRepository.save(entry);
    }

    @Transactional
    public void markUploadCompleting(Path path) {
        SyncEntry entry = requireEntry(path);
        entry.markUploadCompleting(Instant.now());
        entryRepository.save(entry);
    }

    @Transactional
    public void markUploadFailed(Path path, Instant failedAt) {
        SyncEntry entry = requireEntry(path);
        entry.markFailed(failedAt);
        entryRepository.save(entry);
    }

    private void markStatus(Path path, SyncStatus status) {
        SyncEntry entry = requireEntry(path);
        entry.setSyncStatus(status);
        entry.setUpdatedAt(Instant.now());
        entryRepository.save(entry);
    }

    private SyncEntry requireEntry(Path path) {
        SyncRoot root = findRootFor(path).orElseThrow(() ->
                new IllegalStateException(
                        "No manifest root contains path: " + path));
        String relativePath = relativePath(
                Path.of(root.getAbsolutePath()), path);
        return entryRepository
                .findByRootIdAndRelativePath(root.getId(), relativePath)
                .orElseThrow(() -> new IllegalStateException(
                        "No manifest entry exists for path: " + path));
    }

    private List<FileChangeMessage> reconcileRoot(Path configuredRoot)
            throws IOException {
        Path rootPath = validateAndNormalizeRoot(configuredRoot);
        Instant now = Instant.now();
        SyncRoot root = rootRepository.findByAbsolutePath(rootPath.toString())
                .orElseGet(() -> rootRepository.save(new SyncRoot(
                        rootPath.toString(), now)));

        Map<String, SyncEntry> existing = new HashMap<>();
        for (SyncEntry entry : entryRepository.findAllByRootId(root.getId())) {
            existing.put(entry.getRelativePath(), entry);
        }

        Set<String> discovered = new HashSet<>();
        List<FileChangeMessage> messages = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(rootPath)) {
            paths.filter(path -> !path.equals(rootPath))
                    .filter(path -> !Files.isSymbolicLink(path))
                    .forEach(path -> reconcilePresentPath(root, rootPath, path,
                            existing, discovered, messages, now));
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }

        for (SyncEntry entry : existing.values()) {
            if (discovered.contains(entry.getRelativePath())) {
                continue;
            }
            boolean needsDelete = entry.getSyncStatus() != SyncStatus.PENDING_DELETE;
            if (needsDelete) {
                entry.markPendingDelete(now);
                entryRepository.save(entry);
            }
            if (entry.getEntryType() == SyncEntryType.FILE) {
                messages.add(new FileChangeMessage(FileChangeType.DELETE,
                        rootPath.resolve(entry.getRelativePath())));
            }
        }

        root.setLastScannedAt(now);
        rootRepository.save(root);
        return messages;
    }

    private void reconcilePresentPath(
            SyncRoot root,
            Path rootPath,
            Path path,
            Map<String, SyncEntry> existing,
            Set<String> discovered,
            List<FileChangeMessage> messages,
            Instant now
    ) {
        FileMetadata metadata = readMetadata(path);
        String relativePath = relativePath(rootPath, path);
        discovered.add(relativePath);

        SyncEntry entry = existing.get(relativePath);
        if (entry == null) {
            entry = new SyncEntry(root, relativePath,
                    path.getFileName().toString(), metadata.entryType(),
                    metadata.sizeBytes(), metadata.modifiedAt(), now);
            entryRepository.save(entry);
            if (metadata.entryType() == SyncEntryType.FILE) {
                messages.add(new FileChangeMessage(FileChangeType.CREATE, path));
            }
            return;
        }

        boolean changed = differs(entry, metadata)
                || entry.getSyncStatus() == SyncStatus.PENDING_DELETE;
        if (changed) {
            entry.refresh(path.getFileName().toString(), metadata.entryType(),
                    metadata.sizeBytes(), metadata.modifiedAt(), now);
            entryRepository.save(entry);
            if (metadata.entryType() == SyncEntryType.FILE) {
                messages.add(new FileChangeMessage(FileChangeType.MODIFY, path));
            }
        } else if (metadata.entryType() == SyncEntryType.FILE
                && (entry.getSyncStatus() == SyncStatus.PENDING
                || entry.getSyncStatus() == SyncStatus.FAILED)) {
            messages.add(new FileChangeMessage(FileChangeType.CREATE, path));
        }
    }

    private Optional<SyncRoot> findRootFor(Path path) {
        Path normalizedPath = path.toAbsolutePath().normalize();
        Set<Path> configured = new HashSet<>();
        properties.getRoots().forEach(root -> configured.add(root.toAbsolutePath().normalize()));
        return rootRepository.findAll().stream()
                .filter(root -> configured.contains(Path.of(root.getAbsolutePath())))
                .filter(root -> normalizedPath.startsWith(
                        Path.of(root.getAbsolutePath())))
                .max((left, right) -> Integer.compare(
                        left.getAbsolutePath().length(),
                        right.getAbsolutePath().length()));
    }

    private Path validateAndNormalizeRoot(Path root) throws IOException {
        Path normalized = root.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            throw new IllegalArgumentException("Sync root does not exist: " + normalized);
        }
        if (!Files.isDirectory(normalized)) {
            throw new IllegalArgumentException("Sync root is not a directory: " + normalized);
        }
        return normalized;
    }

    private List<FileChangeMessage> reconcileRootUnchecked(Path root) {
        try {
            return reconcileRoot(root);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private FileMetadata readMetadata(Path path) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(path,
                    BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            SyncEntryType type = attributes.isDirectory()
                    ? SyncEntryType.DIRECTORY : SyncEntryType.FILE;
            Long size = type == SyncEntryType.FILE ? attributes.size() : null;
            return new FileMetadata(type, size,
                    attributes.lastModifiedTime().toInstant());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private boolean differs(SyncEntry entry, FileMetadata metadata) {
        return entry.getEntryType() != metadata.entryType()
                || !java.util.Objects.equals(entry.getSizeBytes(), metadata.sizeBytes())
                || !entry.getModifiedAt().equals(metadata.modifiedAt());
    }

    private String relativePath(Path rootPath, Path path) {
        return rootPath.relativize(path.toAbsolutePath().normalize())
                .toString().replace('\\', '/');
    }

    private record FileMetadata(
            SyncEntryType entryType,
            Long sizeBytes,
            Instant modifiedAt
    ) {
    }
}

