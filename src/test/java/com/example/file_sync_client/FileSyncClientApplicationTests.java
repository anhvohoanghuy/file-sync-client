package com.example.file_sync_client;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.file_sync_client.file_service.client.FileServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
class FileSyncClientApplicationTests {

    @Autowired
    private FileServiceClient fileServiceClient;

    @MockitoBean
    private SyncApplicationRunner syncApplicationRunner;

    @Test
    void contextLoadsWithFileServiceClientWired() {
        assertThat(fileServiceClient).isNotNull();
    }
}
