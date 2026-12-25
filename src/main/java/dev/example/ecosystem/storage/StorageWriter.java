package dev.example.ecosystem.storage;

import dev.example.worldcore.api.StorageException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs database writes on one background thread.
 *
 * <p>Back-pressure: at most one batch is in flight. While busy, callers keep
 * accumulating changes in memory and submit a larger batch next time. A batch
 * that fails is kept in {@link #takeFailed()} so the caller can requeue it;
 * nothing is dropped silently.
 */
public final class StorageWriter {

    private final EcosystemRepository repository;
    private final Logger logger;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Ecosystem-Storage");
        thread.setDaemon(false);
        return thread;
    });
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final ConcurrentLinkedQueue<PendingWrites> failed = new ConcurrentLinkedQueue<>();

    public StorageWriter(EcosystemRepository repository, Logger logger) {
        this.repository = repository;
        this.logger = logger;
    }

    public boolean isBusy() {
        return busy.get();
    }

    /** Call only when {@link #isBusy()} is false; main thread only. */
    public void submit(PendingWrites writes) {
        submit(writes, null, new CompletableFuture<>());
    }

    /**
     * Writes the batch, then copies the database. Call only when {@link #isBusy()} is false; main
     * thread only.
     *
     * @param backup the zip file to write, or null for no copy
     * @param done completes when both are done, or fails if either failed
     */
    public void submit(PendingWrites writes, Path backup, CompletableFuture<Void> done) {
        busy.set(true);
        try {
            executor.execute(() -> {
                try {
                    write(writes);
                    if (backup != null) {
                        repository.backUpTo(backup);
                    }
                    done.complete(null);
                } catch (StorageException | RuntimeException | Error e) {
                    done.completeExceptionally(e);
                } finally {
                    busy.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            // Only after shutdown(). Hand the batch back so the caller can save it
            // directly, and do not leave the writer marked busy forever.
            logger.log(Level.SEVERE, "Ecosystem storage is shut down; batch kept", e);
            failed.add(writes);
            done.completeExceptionally(e);
            busy.set(false);
        }
    }

    private void write(PendingWrites writes) throws StorageException {
        try {
            repository.write(writes);
        } catch (StorageException | RuntimeException | Error e) {
            // Errors (e.g. OutOfMemoryError) count too: the batch must not be lost.
            logger.log(Level.SEVERE,
                    "Failed to save ecosystem data; will retry on the next flush", e);
            failed.add(writes);
            throw e;
        }
    }

    public List<PendingWrites> takeFailed() {
        List<PendingWrites> out = new ArrayList<>();
        PendingWrites next;
        while ((next = failed.poll()) != null) {
            out.add(next);
        }
        return out;
    }

    /** Stops accepting work and waits for the running batch to finish. */
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                logger.severe("Timed out waiting for the ecosystem storage thread to finish.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
