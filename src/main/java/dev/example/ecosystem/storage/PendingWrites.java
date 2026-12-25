package dev.example.ecosystem.storage;

import java.util.List;

/**
 * An immutable batch of changes handed from the main thread to the storage
 * thread. Snapshots only; never live objects.
 *
 * @param pruneBefore samples older than this timestamp are deleted
 */
public record PendingWrites(
        List<StoredResource> states,
        List<StoredSample> samples,
        long pruneBefore,
        ExtraData extra
) {

    public PendingWrites {
        states = List.copyOf(states);
        samples = List.copyOf(samples);
    }

    public PendingWrites(
            List<StoredResource> states, List<StoredSample> samples, long pruneBefore) {
        this(states, samples, pruneBefore, ExtraData.empty());
    }

    public boolean isEmpty() {
        return states.isEmpty() && samples.isEmpty() && extra.isEmpty();
    }
}
