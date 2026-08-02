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
        SpringApplication.run(FileSyncClientApplication.class, args);
    }

}
