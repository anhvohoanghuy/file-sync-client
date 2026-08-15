package com.example.file_sync_client;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.file_sync_client.Dto.FileChangeMessage;
import com.example.file_sync_client.Dto.FileChangeType;
import com.example.file_sync_client.file_service.AuthenticationService;
import com.example.file_sync_client.file_service.FileSyncWorker;
import com.example.file_sync_client.file_service.FileWatcherService;
import com.example.file_sync_client.manifest.ManifestService;
import com.example.file_sync_client.manifest.SyncRootsProperties;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.boot.ApplicationArguments;

class SyncApplicationRunnerTests {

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
}
