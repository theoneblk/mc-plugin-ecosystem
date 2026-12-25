package dev.example.ecosystem.storage;

import dev.example.worldcore.api.StorageException;
import java.nio.file.Path;

/**
 * Storage boundary. The rest of the plugin only knows this interface, so the
 * H2 implementation can later be joined by an external database.
 *
 * <p>Implementations must never be called from the main thread except during
 * startup and shutdown.
 */
public interface EcosystemRepository extends AutoCloseable {

    /**
     * Returns the region size the stored data was made with, which every stored
     * region depends on. While there is no such data, {@code configured} is
     * remembered and returned.
     */
    int pinRegionSize(int configured) throws StorageException;

    LoadedData loadAll(long sampleCutoff) throws StorageException;

    ExtraData loadExtra() throws StorageException;

    /** Applies a batch atomically. Safe to repeat (upserts), so retries cannot duplicate. */
    void write(PendingWrites writes) throws StorageException;

    /** Writes a copy of everything stored to a new zip file. */
    void backUpTo(Path file) throws StorageException;

    @Override
    void close();
}
