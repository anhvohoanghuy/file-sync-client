package com.example.file_sync_client.file_service.client;

import com.example.file_sync_client.config.FileServiceProperties;
import com.example.file_sync_client.file_service.error.FileServiceErrorDecoder;
import feign.Retryer;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.ObjectMapper;

/** Feign policy isolated to the upstream file service client. */
public class FileServiceFeignConfiguration {

    @Bean
    ErrorDecoder fileServiceErrorDecoder(
            ObjectMapper objectMapper,
            FileServiceProperties properties
    ) {
        return new FileServiceErrorDecoder(objectMapper, properties);
    }

    @Bean
    Retryer fileServiceRetryer() {
        return Retryer.NEVER_RETRY;
    }
}
