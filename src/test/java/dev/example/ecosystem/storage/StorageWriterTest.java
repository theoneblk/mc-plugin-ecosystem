package dev.example.ecosystem.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import dev.example.worldcore.api.StorageException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class StorageWriterTest {

    private static final Logger LOGGER = Logger.getLogger(StorageWriterTest.class.getName());

    @Test
    void aBackupFollowsItsBatchAndIsSkippedWhenThatFails() throws Exception {
        EcosystemRepository repository = mock(EcosystemRepository.class);
        PendingWrites batch = new PendingWrites(List.of(), List.of(), 0);
        Path file = Path.of("unused.zip");
        StorageWriter writer = new StorageWriter(repository, LOGGER);
        CompletableFuture<Void> done = new CompletableFuture<>();
        writer.submit(batch, file, done);
        done.get(10, TimeUnit.SECONDS);
        InOrder order = inOrder(repository);
        order.verify(repository).write(batch);
        order.verify(repository).backUpTo(file);

        doThrow(new StorageException("disk full", null)).when(repository).write(any());
        CompletableFuture<Void> failed = new CompletableFuture<>();
        writer.submit(batch, file, failed);
        assertThrows(ExecutionException.class, () -> failed.get(10, TimeUnit.SECONDS));
        order.verify(repository).write(batch);
        order.verifyNoMoreInteractions();
        writer.shutdown();
        assertEquals(List.of(batch), writer.takeFailed());
    }

    @Test
    void batchIsKeptForRetryWhenTheWriteFailsWithAnError() throws StorageException {
        EcosystemRepository repository = mock(EcosystemRepository.class);
        doThrow(new OutOfMemoryError("simulated")).when(repository).write(any());
        PendingWrites batch = new PendingWrites(List.of(), List.of(), 0);

        StorageWriter writer = new StorageWriter(repository, LOGGER);
        writer.submit(batch);
        writer.shutdown();

        verify(repository).write(batch);
        assertFalse(writer.isBusy());
        List<PendingWrites> failed = writer.takeFailed();
        assertEquals(1, failed.size());
        assertSame(batch, failed.get(0));
    }

    @Test
    void batchIsKeptForRetryWhenTheWriteFailsWithAnException() throws StorageException {
        EcosystemRepository repository = mock(EcosystemRepository.class);
        doThrow(new StorageException("simulated", null)).when(repository).write(any());
        PendingWrites batch = new PendingWrites(List.of(), List.of(), 0);

        StorageWriter writer = new StorageWriter(repository, LOGGER);
        writer.submit(batch);
        writer.shutdown();

        List<PendingWrites> failed = writer.takeFailed();
        assertEquals(1, failed.size());
        assertSame(batch, failed.get(0));
    }

    @Test
    void submitAfterShutdownKeepsTheBatchAndIsNotBusy() {
        EcosystemRepository repository = mock(EcosystemRepository.class);
        PendingWrites batch = new PendingWrites(List.of(), List.of(), 0);

        StorageWriter writer = new StorageWriter(repository, LOGGER);
        writer.shutdown();
        writer.submit(batch);

        assertFalse(writer.isBusy());
        List<PendingWrites> failed = writer.takeFailed();
        assertEquals(1, failed.size());
        assertSame(batch, failed.get(0));
    }
}
