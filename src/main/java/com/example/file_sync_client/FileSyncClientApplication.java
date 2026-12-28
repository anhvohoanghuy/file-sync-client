package com.example.file_sync_client;

import com.example.file_sync_client.file_service.client.FileServiceClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableFeignClients(clients = FileServiceClient.class)
public class FileSyncClientApplication {

    public static void main(String[] args) {
        if (java.util.Arrays.asList(args).contains("--gui")) {
            com.example.file_sync_client.desktop.ReactDesktop.launch(java.util.Arrays.asList(args).contains("--no-browser"));
            return;
        }
        if (java.util.Arrays.asList(args).contains("--swing")) { com.example.file_sync_client.desktop.SyncDesktop.launch(); return; }
        SpringApplication.run(FileSyncClientApplication.class, args);
    }

}

