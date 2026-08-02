package com.example.file_sync_client.file_service;

import com.example.file_sync_client.Dto.FileChangeMessage;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.concurrent.BlockingQueue;

@Component
public class FileSyncWorker implements Runnable {
    private final BlockingQueue<FileChangeMessage> messageQueue;

    public FileSyncWorker(BlockingQueue<FileChangeMessage> messageQueue) {
        this.messageQueue = messageQueue;
    }

    public boolean enqueue(FileChangeMessage message) {
        boolean accepted = messageQueue.offer(message);
        if (!accepted) {
            System.err.println("Queue đầy, không thể gửi event: "
                    + message.type() + " - " + message.path());
        }
        return accepted;
    }

    @Override
    public void run() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                process(messageQueue.take());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void process(FileChangeMessage message) {
        switch (message.type()) {
            case CREATE, MODIFY -> uploadFile(message.path());
            case DELETE -> deleteRemoteFile(message.path());
            case RESCAN_DIRECTORY -> rescanDirectory(message.path());
        }
    }

    /** Add the upload API call and success/failure persistence here. */
    public void uploadFile(Path path) {
    }

    /** Add the remote-delete API call and success/failure persistence here. */
    public void deleteRemoteFile(Path path) {
    }

    /** Add any remote reconciliation work here. */
    public void rescanDirectory(Path path) {
    }
}
