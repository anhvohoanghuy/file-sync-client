package com.example.file_sync_client.config;

import com.example.file_sync_client.Dto.FileChangeMessage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.WatchService;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

@Configuration
public class SyncConfiguration {

    @Bean
    public BlockingQueue<FileChangeMessage>
    fileChangeQueue() {

        return new LinkedBlockingQueue<>(10_000);
    }

    @Bean
    public WatchService watchService()
            throws IOException {

        return FileSystems
                .getDefault()
                .newWatchService();
    }
}
