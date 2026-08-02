package com.example.file_sync_client.exception;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

/** Logs exceptions that escape from application-managed threads. */
@Component
public class GlobalExceptionHandler implements Thread.UncaughtExceptionHandler {

    private static final Logger LOGGER =
            LogManager.getLogger(GlobalExceptionHandler.class);

    private Thread.UncaughtExceptionHandler previousHandler;

    @PostConstruct
    public void register() {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(this);
        LOGGER.info("Global uncaught exception handler registered");
    }

    @Override
    public void uncaughtException(Thread thread, Throwable exception) {
        LOGGER.error("Uncaught exception in thread '{}'", thread.getName(),
                exception);
    }

    @PreDestroy
    public void restorePreviousHandler() {
        if (Thread.getDefaultUncaughtExceptionHandler() == this) {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler);
        }
    }
}
