package com.example.file_sync_client.file_service;

import com.example.file_sync_client.manifest.SyncRootsProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Component
public class RootConfinedSnapshotService {
    static final int MAX_CAPTURE_ATTEMPTS = 3;

    private final SyncRootsProperties syncRootsProperties;
    private final CaptureHooks hooks;

    @Autowired
    public RootConfinedSnapshotService(SyncRootsProperties syncRootsProperties) {
        this(syncRootsProperties, new CaptureHooks() { });
    }

    RootConfinedSnapshotService(
            SyncRootsProperties syncRootsProperties,
            CaptureHooks hooks
    ) {
        this.syncRootsProperties = Objects.requireNonNull(
                syncRootsProperties, "syncRootsProperties must not be null");
        this.hooks = Objects.requireNonNull(hooks, "hooks must not be null");
    }

    public ImmutableUploadSnapshot capture(Path path) throws IOException {
        Objects.requireNonNull(path, "path must not be null");
        IOException lastInstability = null;
        for (int attempt = 0; attempt < MAX_CAPTURE_ATTEMPTS; attempt++) {
            try {
                return captureAttempt(path);
            } catch (UnstableSnapshotException exception) {
                lastInstability = exception;
            }
        }
        throw new IOException("Cannot capture stable snapshot: " + path,
                lastInstability);
    }

    private ImmutableUploadSnapshot captureAttempt(Path path) throws IOException {
        Path source = path.toAbsolutePath().normalize();
        Path lexicalRoot = deepestConfiguredRoot(source);
        Path realRoot = lexicalRoot.toRealPath();
        Path stagingParent = realRoot.getParent();
        if (stagingParent == null || Files.isSymbolicLink(source)) {
            throw unsafe(path, null);
        }
        FileStore rootStore = Files.getFileStore(realRoot);
        if (!sameStore(rootStore, Files.getFileStore(stagingParent))) {
            throw unsafe(path, null);
        }

        Path stagingDirectory = null;
        Path pin = null;
        try {
            stagingDirectory = createPrivateStagingDirectory(stagingParent);
            if (!sameStore(rootStore, Files.getFileStore(stagingDirectory))) {
                throw unsafe(path, null);
            }
            pin = stagingDirectory.resolve("source.pin");
            hooks.beforePin(source);
            try {
                Files.createLink(pin, source);
            } catch (IOException | UnsupportedOperationException exception) {
                throw unsafe(path, exception);
            }
            hooks.afterPin(source, pin);
            validatePinnedIdentity(path, source, pin, realRoot, rootStore);

            BasicFileAttributes before = attributes(pin);
            List<byte[]> first = readParts(pin);
            hooks.afterFirstRead(source, pin);
            BasicFileAttributes middle = attributes(pin);
            List<byte[]> second = readParts(pin);
            BasicFileAttributes after = attributes(pin);
            if (!stable(before, middle) || !stable(middle, after)
                    || !sameParts(first, second)
                    || totalSize(second) != after.size()) {
                throw new UnstableSnapshotException(path);
            }

            String relative = lexicalRoot.relativize(source)
                    .toString().replace('\\', '/');
            int slash = relative.lastIndexOf('/');
            String directory = slash < 0 ? "" : relative.substring(0, slash);
            String fileName = source.getFileName().toString();
            String contentType = Files.probeContentType(Path.of(fileName));
            if (contentType == null) {
                contentType = "application/octet-stream";
            }
            return new ImmutableUploadSnapshot(
                    fileName, directory, contentType, after.size(),
                    checksum(second), second);
        } finally {
            if (pin != null) {
                Files.deleteIfExists(pin);
            }
            if (stagingDirectory != null) {
                Files.deleteIfExists(stagingDirectory);
                hooks.afterCleanup(stagingDirectory);
            }
        }
    }

    private void validatePinnedIdentity(
            Path requestedPath,
            Path source,
            Path pin,
            Path realRoot,
            FileStore rootStore
    ) throws IOException {
        Path parent = source.getParent();
        if (parent == null || !parent.toRealPath().startsWith(realRoot)
                || Files.isSymbolicLink(source)) {
            throw unsafe(requestedPath, null);
        }
        BasicFileAttributes sourceAttributes = attributes(source);
        BasicFileAttributes pinAttributes = attributes(pin);
        Object sourceKey = sourceAttributes.fileKey();
        Object pinKey = pinAttributes.fileKey();
        if (!sourceAttributes.isRegularFile() || !pinAttributes.isRegularFile()) {
            throw unsafe(requestedPath, new IOException("non-regular identity"));
        }
        boolean keysAvailable = sourceKey != null && pinKey != null;
        if ((sourceKey == null) != (pinKey == null)
                || keysAvailable && !sourceKey.equals(pinKey)
                || !Files.isSameFile(source, pin)) {
            throw unsafe(requestedPath, new IOException("file identity mismatch"));
        }
        if (sourceAttributes.size() != pinAttributes.size()) {
            throw unsafe(requestedPath, new IOException("identity size mismatch"));
        }
        if (!sameStore(rootStore, Files.getFileStore(source))
                || !sameStore(rootStore, Files.getFileStore(pin))) {
            throw unsafe(requestedPath, new IOException("file store mismatch"));
        }
    }

    private Path createPrivateStagingDirectory(Path parent) throws IOException {
        Path directory = Files.createTempDirectory(parent, ".file-sync-pin-");
        try {
            if (Files.getFileAttributeView(directory,
                    java.nio.file.attribute.PosixFileAttributeView.class) != null) {
                Files.setPosixFilePermissions(directory, Set.of(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE));
            } else {
                AclFileAttributeView acl = Files.getFileAttributeView(
                        directory, AclFileAttributeView.class);
                if (acl == null) {
                    throw new IOException(
                            "Filesystem cannot create owner-only staging");
                }
                AclEntry ownerOnly = AclEntry.newBuilder()
                        .setType(AclEntryType.ALLOW)
                        .setPrincipal(acl.getOwner())
                        .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                        .setFlags(AclEntryFlag.DIRECTORY_INHERIT,
                                AclEntryFlag.FILE_INHERIT)
                        .build();
                acl.setAcl(List.of(ownerOnly));
            }
            return directory;
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(directory);
            throw exception;
        }
    }

    private List<byte[]> readParts(Path pin) throws IOException {
        List<byte[]> parts = new ArrayList<>();
        try (InputStream input = Files.newInputStream(pin, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[FileSyncWorker.MAX_PART_SIZE_BYTES];
            int used = 0;
            while (true) {
                int count = input.read(buffer, used, buffer.length - used);
                if (count < 0) {
                    if (used > 0) {
                        parts.add(Arrays.copyOf(buffer, used));
                    }
                    return parts;
                }
                used += count;
                if (used == buffer.length) {
                    parts.add(buffer);
                    buffer = new byte[FileSyncWorker.MAX_PART_SIZE_BYTES];
                    used = 0;
                }
            }
        }
    }

    private BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS);
    }

    private boolean stable(BasicFileAttributes left, BasicFileAttributes right) {
        return Objects.equals(left.fileKey(), right.fileKey())
                && left.size() == right.size()
                && left.lastModifiedTime().equals(right.lastModifiedTime());
    }

    private boolean sameParts(List<byte[]> left, List<byte[]> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            if (!Arrays.equals(left.get(index), right.get(index))) {
                return false;
            }
        }
        return true;
    }

    private long totalSize(List<byte[]> parts) {
        return parts.stream().mapToLong(part -> part.length).sum();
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

    private Path deepestConfiguredRoot(Path source) throws IOException {
        return syncRootsProperties.getRoots().stream()
                .map(root -> root.toAbsolutePath().normalize())
                .filter(source::startsWith)
                .max((left, right) -> Integer.compare(
                        left.getNameCount(), right.getNameCount()))
                .orElseThrow(() -> unsafe(source, null));
    }

    private boolean sameStore(FileStore left, FileStore right) {
        return left.equals(right)
                || left.name().equals(right.name())
                && left.type().equals(right.type());
    }

    private IOException unsafe(Path path, Throwable cause) {
        return new IOException("Cannot capture safe snapshot: " + path, cause);
    }

    public static final class ImmutableUploadSnapshot {
        private final String fileName;
        private final String relativeDirectory;
        private final String contentType;
        private final long size;
        private final String checksum;
        private final List<byte[]> parts;

        public ImmutableUploadSnapshot(
                String fileName,
                String relativeDirectory,
                String contentType,
                long size,
                String checksum,
                List<byte[]> parts
        ) {
            this.fileName = Objects.requireNonNull(fileName);
            this.relativeDirectory = Objects.requireNonNull(relativeDirectory);
            this.contentType = Objects.requireNonNull(contentType);
            this.size = size;
            this.checksum = Objects.requireNonNull(checksum);
            this.parts = deepCopy(parts);
        }

        public String fileName() { return fileName; }
        public String relativeDirectory() { return relativeDirectory; }
        public String contentType() { return contentType; }
        public long size() { return size; }
        public String checksum() { return checksum; }
        public List<byte[]> parts() { return deepCopy(parts); }

        private static List<byte[]> deepCopy(List<byte[]> source) {
            return source.stream().map(byte[]::clone).toList();
        }
    }

    interface CaptureHooks {
        default void beforePin(Path source) throws IOException { }
        default void afterPin(Path source, Path pin) throws IOException { }
        default void afterFirstRead(Path source, Path pin) throws IOException { }
        default void afterCleanup(Path stagingDirectory) throws IOException { }
    }

    private static final class UnstableSnapshotException extends IOException {
        private UnstableSnapshotException(Path path) {
            super("File changed while capturing snapshot: " + path);
        }
    }
}
